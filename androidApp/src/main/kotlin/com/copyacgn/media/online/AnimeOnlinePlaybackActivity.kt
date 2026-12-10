// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.media.online

import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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

/** Full-screen AndroidX Media3 host for resolved public anime playback sources. */
@OptIn(UnstableApi::class)
class AnimeOnlinePlaybackActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private var playbackError by mutableStateOf<String?>(null)
    private var currentSpeed by mutableStateOf(1f)
    private var progressKey: String = ""
    private var pendingResumePositionMs: Long = 0L
    private var shouldResumeAfterStop = false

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
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterImmersiveMode()

        val rawUri = intent.getStringExtra(EXTRA_URI)?.takeIf(String::isNotBlank)
        val protocol = intent.getStringExtra(EXTRA_PROTOCOL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "CopyACGN 在线播放" }
        progressKey = intent.getStringExtra(EXTRA_PROGRESS_KEY)
            ?.takeIf { it.isNotBlank() && it.length <= 512 && it.none { ch -> ch.code < 0x20 } }
            .orEmpty()

        if (rawUri == null || !(rawUri.startsWith("https://", true) || rawUri.startsWith("http://", true))) {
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
            .setUri(Uri.parse(rawUri))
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
                playbackError = error.toFriendlyPlaybackMessage()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && pendingResumePositionMs > 0L) {
                    val saved = pendingResumePositionMs
                    pendingResumePositionMs = 0L
                    val duration = exoPlayer.duration
                    if (duration != C.TIME_UNSET && duration > 0L) {
                        if (saved < (duration - RESUME_END_GUARD_MS).coerceAtLeast(0L)) {
                            exoPlayer.seekTo(saved)
                            Toast.makeText(this@AnimeOnlinePlaybackActivity, "已恢复上次播放进度", Toast.LENGTH_SHORT).show()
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

        setContent {
            MaterialTheme {
                OnlinePlaybackScreen(
                    player = player,
                    title = title,
                    errorMessage = playbackError,
                    currentSpeed = currentSpeed,
                    onBack = ::finish,
                    onSpeedSelected = ::setPlaybackSpeed,
                    onRetry = ::retryPlayback,
                )
            }
        }

        player?.prepare()
        player?.playWhenReady = true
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
        if (hasFocus) enterImmersiveMode()
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressSaver)
        savePlaybackProgress()
        player?.release()
        player = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = speed.takeIf { it in SUPPORTED_SPEEDS } ?: 1f
        currentSpeed = safeSpeed
        player?.setPlaybackParameters(PlaybackParameters(safeSpeed))
    }

    private fun retryPlayback() {
        playbackError = null
        player?.let {
            it.prepare()
            it.play()
        }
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
            (duration != C.TIME_UNSET && duration > 0L && position >= (duration - RESUME_END_GUARD_MS).coerceAtLeast(0L))
        if (reachedEnd || position <= 2_000L) {
            clearSavedPosition()
        } else {
            progressPreferences.edit().putLong(key, position).apply()
        }
    }

    private fun clearSavedPosition() {
        if (progressKey.isNotBlank()) progressPreferences.edit().remove(progressKey).apply()
    }

    @Suppress("DEPRECATION")
    private fun enterImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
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

        private const val PROGRESS_PREFERENCES = "copyacgn.online.playback.progress"
        private const val PROGRESS_SAVE_INTERVAL_MS = 5_000L
        private const val SEEK_INCREMENT_MS = 10_000L
        private const val RESUME_END_GUARD_MS = 15_000L
        private val SUPPORTED_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun OnlinePlaybackScreen(
    player: ExoPlayer?,
    title: String,
    errorMessage: String?,
    currentSpeed: Float,
    onBack: () -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onRetry: () -> Unit,
) {
    var speedMenuExpanded by androidx.compose.runtime.remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (player != null) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        this.player = player
                        useController = true
                        controllerAutoShow = true
                        controllerShowTimeoutMs = 4_000
                        controllerHideOnTouch = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        keepScreenOn = true
                    }
                },
                update = { view -> if (view.player !== player) view.player = player },
                modifier = Modifier.fillMaxSize(),
            )
        }

        Row(
            modifier = Modifier.align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Text(
                title,
                modifier = Modifier.weight(1f),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            Box {
                TextButton(onClick = { speedMenuExpanded = true }) {
                    Text("${speedLabel(currentSpeed)}×", color = Color.White)
                }
                DropdownMenu(
                    expanded = speedMenuExpanded,
                    onDismissRequest = { speedMenuExpanded = false },
                ) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                        DropdownMenuItem(
                            text = { Text("${speedLabel(speed)}×") },
                            onClick = {
                                onSpeedSelected(speed)
                                speedMenuExpanded = false
                            },
                        )
                    }
                }
            }
        }

        errorMessage?.let { message ->
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp),
                color = Color(0xEE292929),
                contentColor = Color.White,
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("播放遇到问题", style = MaterialTheme.typography.titleSmall)
                    Text(message, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onRetry) { Text("重试播放") }
                    }
                }
            }
        }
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
        else -> "播放失败（$errorCodeName）。可以重试，或返回后更换播放线路。"
    }
}
