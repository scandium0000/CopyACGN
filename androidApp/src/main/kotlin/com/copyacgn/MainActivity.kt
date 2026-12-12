// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.copyacgn.download.DownloadCenterActivity
import com.copyacgn.download.CopyDownloadManager
import com.copyacgn.download.DownloadPackage
import com.copyacgn.download.DownloadRequest
import com.copyacgn.download.DownloadResource
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.DownloadPlan
import com.copyacgn.domain.model.DownloadFormat
import androidx.lifecycle.lifecycleScope
import android.widget.Toast
import kotlinx.coroutines.launch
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
                onQueueDownloadPlans = { plans ->
                    lifecycleScope.launch {
                        try {
                            var addedCount = 0
                            val failedTitles = mutableListOf<String>()
                            plans.forEach { plan ->
                                try {
                                val packageType = when (plan.outputFormat) {
                                    DownloadFormat.EPUB -> DownloadPackage.EPUB
                                    DownloadFormat.CBZ -> DownloadPackage.CBZ
                                    DownloadFormat.MP4 -> DownloadPackage.MP4
                                }
                                CopyDownloadManager.enqueue(
                                    this@MainActivity,
                                    DownloadRequest(
                                        title = plan.title,
                                        packageType = packageType,
                                        resources = plan.resources.map { resource ->
                                            DownloadResource(resource.fileName, resource.url, resource.mimeType, resource.textContent, resource.isCover)
                                        },
                                        contentId = plan.contentId,
                                        sourceId = plan.sourceId,
                                        contentType = plan.contentType,
                                        author = plan.author,
                                        description = plan.description,
                                        downloadPermissionConfirmed = true,
                                        hlsManifestUrl = plan.hlsManifestUrl,
                                        requestHeaders = plan.requestHeaders,
                                        expiresAtEpochMs = plan.expiresAtEpochMs,
                                    ),
                                )
                                addedCount++
                                } catch (failure: Exception) {
                                    failedTitles += "${plan.title}: ${failure.message ?: "创建失败"}"
                                }
                            }
                            val notice = if (failedTitles.isEmpty()) "已加入 $addedCount 个下载任务" else "已加入 $addedCount 个任务，${failedTitles.size} 个失败：${failedTitles.first()}"
                            Toast.makeText(this@MainActivity, notice, Toast.LENGTH_LONG).show()
                            if (addedCount > 0) startActivity(Intent(this@MainActivity, DownloadCenterActivity::class.java))
                        } catch (failure: Exception) {
                            Toast.makeText(this@MainActivity, failure.message ?: "创建下载任务失败", Toast.LENGTH_LONG).show()
                        }
                    }
                },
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
