// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.copyacgn.ui.reader.LocalReaderImmersiveSystemUi
import com.copyacgn.download.DownloadCenterActivity
import com.copyacgn.download.OfflineArchiveReaderActivity
import com.copyacgn.download.AndroidDownloadTaskStore
import com.copyacgn.data.AndroidUserDataStore
import com.copyacgn.download.CopyDownloadManager
import com.copyacgn.download.DownloadPackage
import com.copyacgn.download.DownloadRequest
import com.copyacgn.download.DownloadResource
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.DownloadPlan
import com.copyacgn.domain.model.DownloadFormat
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.playback.AnimePlaybackTarget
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
        val userData = AndroidUserDataStore.get(this)
        setContent {
            CompositionLocalProvider(
                LocalReaderImmersiveSystemUi provides { immersive ->
                    this@MainActivity.applyReaderImmersiveSystemUi(immersive)
                },
            ) {
            App(
                libraryRepositoryOverride = userData.libraryRepository,
                browseHistoryRepositoryOverride = userData.browseHistoryRepository,
                progressRepositoryOverride = userData.progressRepository,
                downloadTaskRepositoryOverride = AndroidDownloadTaskStore.repository,
                onOpenDownloadedFile = ::openDownloadedFile,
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
                                        itemId = plan.itemId,
                                        groupId = plan.groupId,
                                        itemTitle = plan.itemTitle,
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
                onPlayOnlineVideo = { coordinator, initialAttempt, displayTitle, animeStructure, episodeTargets, resolver ->
                    val contentId = initialAttempt.candidate.contentId
                    val initialEpisode = initialAttempt.candidate.episode
                    val exactIndex = episodeTargets.indexOfFirst { it.episode.id == initialEpisode.id }
                    val numberIndex = initialEpisode.number?.let { number -> episodeTargets.indexOfFirst { it.episode.number == number } } ?: -1
                    val titleIndex = episodeTargets.indexOfFirst { it.episode.title == initialEpisode.title }
                    val initialTargetIndex = when {
                        exactIndex >= 0 -> exactIndex
                        numberIndex >= 0 -> numberIndex
                        titleIndex >= 0 -> titleIndex
                        else -> 0
                    }
                    val episodeId = initialEpisode.id.value
                    val sessionId = AnimePlaybackSessionRegistry.register(
                        AnimePlaybackSession(
                            coordinator = coordinator,
                            initialAttempt = initialAttempt,
                            title = displayTitle,
                            progressKey = "${contentId.value}::$episodeId",
                            contentId = contentId,
                            animeStructure = animeStructure,
                            episodeTargets = episodeTargets,
                            initialTargetIndex = initialTargetIndex,
                            resolver = resolver,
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

    private fun openDownloadedFile(rawPath: String): Boolean {
        return runCatching {
            val file = java.io.File(rawPath).canonicalFile
            val root = CopyDownloadManager.outputRoot(this).canonicalFile
            require(file.isFile && file.path.startsWith(root.path + java.io.File.separator)) {
                "下载文件不存在或不在 CopyACGN 下载目录内。"
            }
            when (file.extension.lowercase()) {
                "cbz", "epub" -> startActivity(Intent(this, OfflineArchiveReaderActivity::class.java).apply {
                    putExtra(OfflineArchiveReaderActivity.EXTRA_FILE_PATH, file.absolutePath)
                })
                "mp4" -> startActivity(Intent(this, LocalVideoLibraryActivity::class.java).apply {
                    putExtra(LocalVideoLibraryActivity.EXTRA_DOWNLOAD_FILE, file.absolutePath)
                })
                else -> error("暂不支持打开此类离线文件。")
            }
            true
        }.getOrElse { failure ->
            Toast.makeText(this, failure.message ?: "无法打开离线文件，将尝试在线打开。", Toast.LENGTH_LONG).show()
            false
        }
    }
}
