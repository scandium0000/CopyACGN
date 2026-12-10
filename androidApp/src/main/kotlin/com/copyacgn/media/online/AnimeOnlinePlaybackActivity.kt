// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.media.online

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView

/** Android-only Media3 host for resolved public anime playback sources. */
class AnimeOnlinePlaybackActivity : Activity() {
    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val uri = intent.getStringExtra(EXTRA_URI)?.takeIf(String::isNotBlank)
        val protocol = intent.getStringExtra(EXTRA_PROTOCOL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (uri == null) {
            Toast.makeText(this, "播放地址无效。", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val headerPairs = intent.getStringArrayListExtra(EXTRA_HEADERS).orEmpty()
        val headers = buildMap {
            var index = 0
            while (index + 1 < headerPairs.size) {
                val name = headerPairs[index]
                val value = headerPairs[index + 1]
                if (name.isNotBlank() && name.none { it == '\r' || it == '\n' } && value.none { it == '\r' || it == '\n' }) {
                    put(name, value)
                }
                index += 2
            }
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("CopyACGN/1.0 (Android Media3)")
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(false)

        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(uri))
        intent.getStringExtra(EXTRA_MIME_TYPE)?.takeIf(String::isNotBlank)?.let { mediaItemBuilder.setMimeType(it) }
        if (protocol == "HLS") mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        val mediaItem = mediaItemBuilder.build()

        val exoPlayer = ExoPlayer.Builder(this).build()
        player = exoPlayer
        val playerView = PlayerView(this).apply {
            player = exoPlayer
            useController = true
            controllerAutoShow = true
            controllerShowTimeoutMs = 3_000
            keepScreenOn = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        setContentView(playerView)
        title.takeIf(String::isNotBlank)?.let { setTitle(it) }

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    this@AnimeOnlinePlaybackActivity,
                    "播放失败：${error.errorCodeName}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        })

        when (protocol) {
            "HLS" -> exoPlayer.setMediaSource(HlsMediaSource.Factory(httpFactory).createMediaSource(mediaItem))
            "PROGRESSIVE" -> exoPlayer.setMediaItem(mediaItem)
            else -> {
                Toast.makeText(this, "当前播放格式暂未接入 Media3。", Toast.LENGTH_LONG).show()
                finish()
                return
            }
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URI = "com.copyacgn.media.online.URI"
        const val EXTRA_TITLE = "com.copyacgn.media.online.TITLE"
        const val EXTRA_PROTOCOL = "com.copyacgn.media.online.PROTOCOL"
        const val EXTRA_MIME_TYPE = "com.copyacgn.media.online.MIME_TYPE"
        const val EXTRA_HEADERS = "com.copyacgn.media.online.HEADERS"
    }
}
