// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.copyacgn.download.DownloadCenterActivity
import com.copyacgn.media.local.LocalVideoLibraryActivity
import com.copyacgn.media.online.AnimeOnlinePlaybackActivity
import com.copyacgn.media.online.AnimePlaybackSession
import com.copyacgn.media.online.AnimePlaybackSessionRegistry

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            App(
                onOpenLocalVideos = { startActivity(Intent(this, LocalVideoLibraryActivity::class.java)) },
                onOpenDownloads = { startActivity(Intent(this, DownloadCenterActivity::class.java)) },
                onPlayOnlineVideo = { coordinator, initialAttempt, displayTitle ->
                    val contentId = initialAttempt.candidate.contentId.value
                    val episodeId = initialAttempt.candidate.episode.id.value
                    val sessionId = AnimePlaybackSessionRegistry.register(
                        AnimePlaybackSession(
                            coordinator = coordinator,
                            initialAttempt = initialAttempt,
                            title = displayTitle,
                            progressKey = "$contentId::$episodeId",
                        ),
                    )
                    try {
                        startActivity(Intent(this, AnimeOnlinePlaybackActivity::class.java).apply {
                            putExtra(AnimeOnlinePlaybackActivity.EXTRA_SESSION_ID, sessionId)
                        })
                    } catch (failure: Throwable) {
                        AnimePlaybackSessionRegistry.cancel(sessionId)
                        throw failure
                    }
                },
            )
        }
    }
}
