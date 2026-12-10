// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.copyacgn.media.local.LocalVideoLibraryActivity
import com.copyacgn.media.online.AnimeOnlinePlaybackActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            App(
                onOpenLocalVideos = { startActivity(Intent(this, LocalVideoLibraryActivity::class.java)) },
                onPlayOnlineVideo = { source, contentId, episodeId, displayTitle ->
                    val headers = ArrayList<String>()
                    source.requestHeaders.forEach { (name, value) -> headers += name; headers += value }
                    startActivity(Intent(this, AnimeOnlinePlaybackActivity::class.java).apply {
                        putExtra(AnimeOnlinePlaybackActivity.EXTRA_URI, source.uri)
                        putExtra(AnimeOnlinePlaybackActivity.EXTRA_TITLE, displayTitle)
                        putExtra(AnimeOnlinePlaybackActivity.EXTRA_PROTOCOL, source.protocol.name)
                        putExtra(AnimeOnlinePlaybackActivity.EXTRA_MIME_TYPE, source.mimeType)
                        putExtra(AnimeOnlinePlaybackActivity.EXTRA_PROGRESS_KEY, "$contentId::$episodeId")
                        putStringArrayListExtra(AnimeOnlinePlaybackActivity.EXTRA_HEADERS, headers)
                    })
                },
            )
        }
    }
}
