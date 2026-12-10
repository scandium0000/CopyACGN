// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.media.online

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Stable native Activity host for online Media3 playback. */
@OptIn(UnstableApi::class)
class AnimeOnlinePlaybackActivity : Activity() {
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var speedButton: TextView? = null
    private var progressKey: String = ""
    private var pendingResumePositionMs: Long = 0L
    private var shouldResumeAfterStop = false
    private var currentSpeed = 1f

    private val progressPreferences by lazy {
        getSharedPreferences(PROGRESS_PREFERENCES, MODE_PRIVATE)
    }
    private val progressHandler = Handler(Looper.getMainLooper())
    private val progressSaver = object : Runnable {
        override fun run() {
            savePlaybackProgress()
            progressHandler.postDelayed(this, PROGRESS_SAVE_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val rawUri = intent.getStringExtra(EXTRA_URI)?.takeIf(String::isNotBlank)
        val protocol = intent.getStringExtra(EXTRA_PROTOCOL).orEmpty().uppercase()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "CopyACGN 在线播放" }
        progressKey = intent.getStringExtra(EXTRA_PROGRESS_KEY)
            ?.takeIf { it.isNotBlank() && it.length <= 512 && it.none { ch -> ch.code < 0x20 } }
            .orEmpty()

        val parsedUri = rawUri?.let(Uri::parse)
        if (parsedUri == null || parsedUri.scheme !in setOf("http", "https") || parsedUri.host.isNullOrBlank()) {
            Toast.makeText(this, "播放地址无效。", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val headerPairs = intent.getStringArrayListExtra(EXTRA_HEADERS).orEmpty()
        val headers = buildMap {
            var index = 0
            while (index + 1 < headerPairs.size) {
                val name = headerPairs[index].trim()
                val value = headerPairs[index + 1]
                if (name.isNotBlank() && name.length <= 128 && name.none { it == '\r' || it == '\n' } &&
                    value.length <= 4_096 && value.none { it == '\r' || it == '\n' }
                ) {
                    put(name, value)
                }
                index += 2
            }
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("CopyACGN/1.1 (Android Media3)")
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(false)

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(parsedUri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
        intent.getStringExtra(EXTRA_MIME_TYPE)?.takeIf(String::isNotBlank)?.let { mediaItemBuilder.setMimeType(it) }
        if (protocol == "HLS") mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        val mediaItem = mediaItemBuilder.build()

        val exoPlayer = ExoPlayer.Builder(this).build().apply {
            setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            setHandleAudioBecomingNoisy(true)
        }
        player = exoPlayer
        pendingResumePositionMs = loadSavedPosition()

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    this@AnimeOnlinePlaybackActivity,
                    error.toFriendlyPlaybackMessage(),
                    Toast.LENGTH_LONG,
                ).show()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && pendingResumePositionMs > 0L) {
                    val duration = exoPlayer.duration
                    if (duration != C.TIME_UNSET && duration > 0L) {
                        val saved = pendingResumePositionMs
                        pendingResumePositionMs = 0L
                        if (saved < (duration - RESUME_END_GUARD_MS).coerceAtLeast(0L)) {
                            exoPlayer.seekTo(saved)
                            Toast.makeText(
                                this@AnimeOnlinePlaybackActivity,
                                "已恢复上次播放进度",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            clearSavedPosition()
                        }
                    }
                }
                if (playbackState == Player.STATE_ENDED) clearSavedPosition()
            }
        })

        when (protocol) {
            "HLS" -> exoPlayer.setMediaSource(HlsMediaSource.Factory(httpFactory).createMediaSource(mediaItem))
            "PROGRESSIVE" -> exoPlayer.setMediaItem(mediaItem)
            else -> {
                exoPlayer.release()
                player = null
                Toast.makeText(this, "当前播放格式暂未接入 Media3。", Toast.LENGTH_LONG).show()
                finish()
                return
            }
        }

        // Keep the playback host on the previously working Activity + PlayerView path.
        setContentView(buildPlayerLayout(exoPlayer, title))
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        // Defer system-bar changes until the DecorView is attached to the window.
        // Accessing Window.insetsController during Activity.onCreate can crash on API 30+.
        scheduleImmersiveMode()

        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    override fun onStart() {
        super.onStart()
        progressHandler.removeCallbacks(progressSaver)
        progressHandler.postDelayed(progressSaver, PROGRESS_SAVE_INTERVAL_MS)
        if (shouldResumeAfterStop) {
            player?.play()
            shouldResumeAfterStop = false
        }
    }

    override fun onPause() {
        savePlaybackProgress()
        super.onPause()
    }

    override fun onStop() {
        shouldResumeAfterStop = player?.let {
            it.playWhenReady && it.playbackState != Player.STATE_ENDED
        } ?: false
        savePlaybackProgress()
        player?.pause()
        progressHandler.removeCallbacks(progressSaver)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) scheduleImmersiveMode()
    }

    private fun scheduleImmersiveMode() {
        val decorView = window.decorView
        decorView.post {
            if (!isFinishing && !isDestroyed && decorView.isAttachedToWindow) {
                enterImmersiveMode(decorView)
            }
        }
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressSaver)
        savePlaybackProgress()
        playerView?.player = null
        playerView = null
        player?.release()
        player = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun buildPlayerLayout(exoPlayer: ExoPlayer, title: String): FrameLayout {
        val root = FrameLayout(this).apply {
            contentDescription = PLAYER_SURFACE_CONTENT_DESCRIPTION
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setBackgroundColor(Color.BLACK)
        }

        val view = PlayerView(this).apply {
            player = exoPlayer
            useController = true
            controllerAutoShow = true
            controllerShowTimeoutMs = 4_000
            controllerHideOnTouch = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            keepScreenOn = true
        }
        playerView = view
        root.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(3), dp(10), dp(3))
            background = ColorDrawable(Color.argb(155, 0, 0, 0))
        }

        val backButton = TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "返回"
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }
        topBar.addView(backButton, LinearLayout.LayoutParams(dp(44), dp(48)))

        val titleView = TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(
            titleView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(8)
            },
        )

        val speed = TextView(this).apply {
            text = "1.0×"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            contentDescription = "播放速度"
            isClickable = true
            isFocusable = true
            setOnClickListener { showSpeedMenu() }
        }
        speedButton = speed
        topBar.addView(speed, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))

        root.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(52),
                Gravity.TOP,
            ),
        )
        return root
    }

    private fun showSpeedMenu() {
        val anchor = speedButton ?: return
        val popup = PopupMenu(this, anchor)
        SUPPORTED_SPEEDS.forEachIndexed { index, speed ->
            popup.menu.add(Menu.NONE, index, index, "${speedLabel(speed)}×")
        }
        popup.setOnMenuItemClickListener { item ->
            val speed = SUPPORTED_SPEEDS.getOrNull(item.itemId) ?: return@setOnMenuItemClickListener false
            currentSpeed = speed
            player?.setPlaybackParameters(PlaybackParameters(speed))
            anchor.text = "${speedLabel(speed)}×"
            true
        }
        popup.show()
    }

    private fun loadSavedPosition(): Long {
        if (progressKey.isBlank()) return 0L
        return progressPreferences.getLong(progressKey, 0L).coerceAtLeast(0L)
    }

    private fun savePlaybackProgress() {
        val key = progressKey
        val activePlayer = player
        if (key.isBlank() || activePlayer == null) return

        val duration = activePlayer.duration
        val position = activePlayer.currentPosition.coerceAtLeast(0L)
        val reachedEnd = activePlayer.playbackState == Player.STATE_ENDED ||
            (duration != C.TIME_UNSET && duration > 0L &&
                position >= (duration - RESUME_END_GUARD_MS).coerceAtLeast(0L))
        if (reachedEnd || position <= 2_000L) {
            clearSavedPosition()
        } else {
            progressPreferences.edit().putLong(key, position).apply()
        }
    }

    private fun clearSavedPosition() {
        if (progressKey.isNotBlank()) progressPreferences.edit().remove(progressKey).apply()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    @Suppress("DEPRECATION")
    private fun enterImmersiveMode(decorView: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Use the already-created DecorView rather than Window.insetsController.
            // A nullable controller is a no-op, not a fatal Activity startup error.
            decorView.windowInsetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                )
        }
    }

    companion object {
        const val EXTRA_URI = "com.copyacgn.media.online.URI"
        const val EXTRA_TITLE = "com.copyacgn.media.online.TITLE"
        const val EXTRA_PROTOCOL = "com.copyacgn.media.online.PROTOCOL"
        const val EXTRA_MIME_TYPE = "com.copyacgn.media.online.MIME_TYPE"
        const val EXTRA_HEADERS = "com.copyacgn.media.online.HEADERS"
        const val EXTRA_PROGRESS_KEY = "com.copyacgn.media.online.PROGRESS_KEY"
        const val PLAYER_SURFACE_CONTENT_DESCRIPTION = "CopyACGN 在线播放器"

        private const val PROGRESS_PREFERENCES = "copyacgn.online.playback.progress"
        private const val PROGRESS_SAVE_INTERVAL_MS = 5_000L
        private const val SEEK_INCREMENT_MS = 10_000L
        private const val RESUME_END_GUARD_MS = 15_000L
        private val SUPPORTED_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    }
}

private fun speedLabel(speed: Float): String = when (speed) {
    0.75f -> "0.75"
    1f -> "1.0"
    1.25f -> "1.25"
    1.5f -> "1.5"
    1.75f -> "1.75"
    2f -> "2.0"
    else -> "1.0"
}

private fun PlaybackException.toFriendlyPlaybackMessage(): String {
    val code = errorCodeName.uppercase()
    return when {
        "NETWORK_CONNECTION" in code || "TIMEOUT" in code -> "网络连接不稳定或请求超时。请检查网络后重试。"
        "BAD_HTTP_STATUS" in code -> "媒体服务器暂时无法提供视频资源，可能是源站状态或链接有效期导致。"
        "DECODING_FORMAT_UNSUPPORTED" in code -> "设备暂不支持该视频的编码格式。"
        "DECODING" in code -> "视频解码失败，请尝试其他播放线路。"
        "PARSING_MANIFEST" in code -> "播放清单无法读取，可能是视频源暂时不可用。"
        "PARSING" in code -> "媒体数据格式异常，无法继续播放。"
        else -> "播放失败（$errorCodeName）。可以返回后更换播放线路。"
    }
}
