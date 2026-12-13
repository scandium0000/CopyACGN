// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.repository

import com.copyacgn.domain.model.Chapter
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentOrigin
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.DownloadStatus
import com.copyacgn.domain.model.DownloadTask
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.Season
import com.copyacgn.domain.model.SeasonId
import com.copyacgn.domain.model.Volume
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.model.WorkSummary

/** Merges completed local downloads into network details and can synthesize an offline detail. */
object OfflineDetailMerger {
    fun merge(remote: WorkDetail, tasks: List<DownloadTask>): WorkDetail {
        val local = completedTasks(remote.summary.id, tasks)
        if (local.isEmpty()) return remote
        val mergedStructure = when (val structure = remote.structure) {
            is ContentStructure.Manga -> structure.copy(
                chapters = (structure.chapters + local.mapNotNull { task ->
                    task.itemId?.let { id -> Chapter(ChapterId(id), task.itemTitle ?: sectionTitle(task), number = numberOf(task.itemTitle ?: sectionTitle(task))) }
                }).distinctBy { it.id },
            )
            is ContentStructure.LightNovel -> structure.copy(
                volumes = (structure.volumes + local.mapNotNull { task ->
                    task.itemId?.let { id -> Volume(VolumeId(id), task.itemTitle ?: sectionTitle(task), numberOf(task.itemTitle ?: sectionTitle(task))) }
                }).distinctBy { it.id },
            )
            is ContentStructure.Anime -> {
                val episodeTasks = local.filter { it.itemId != null }
                val localLines = episodeTasks.mapNotNull { it.groupId?.takeIf(String::isNotBlank) }
                    .distinct().map { id -> Season(SeasonId(id), "已下载线路") }
                val localEpisodes = episodeTasks.mapNotNull { task ->
                    val line = task.groupId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val episodeId = task.itemId ?: return@mapNotNull null
                    Episode(EpisodeId(episodeId), SeasonId(line), task.itemTitle ?: sectionTitle(task), numberOf(task.itemTitle ?: sectionTitle(task)))
                }
                structure.copy(
                    seasons = (structure.seasons + localLines).distinctBy { it.id },
                    episodes = (structure.episodes + localEpisodes).distinctBy { it.id },
                )
            }
        }
        return remote.copy(structure = mergedStructure)
    }

    fun fromDownloads(contentId: ContentId, tasks: List<DownloadTask>): WorkDetail? {
        val local = completedTasks(contentId, tasks).filter { !it.itemId.isNullOrBlank() }
        if (local.isEmpty()) return null
        val first = local.first()
        val title = first.itemTitle?.let { first.contentTitle.removeSuffix(" - $it") }
            ?.takeIf(String::isNotBlank) ?: first.contentTitle.substringBefore(" - ").ifBlank { first.contentTitle }
        val contentType = when (first.contentType) {
            DownloadContentType.MANGA -> ContentType.MANGA
            DownloadContentType.LIGHT_NOVEL -> ContentType.LIGHT_NOVEL
            DownloadContentType.ANIME -> ContentType.ANIME
        }
        val summary = WorkSummary(contentId, contentType, ContentOrigin.LOCAL, title)
        val structure = when (contentType) {
            ContentType.MANGA -> ContentStructure.Manga(
                chapters = local.mapNotNull { task -> task.itemId?.let { id ->
                    val section = task.itemTitle ?: sectionTitle(task)
                    Chapter(ChapterId(id), section, number = numberOf(section))
                } }.distinctBy { it.id },
            )
            ContentType.LIGHT_NOVEL -> ContentStructure.LightNovel(
                volumes = local.mapNotNull { task -> task.itemId?.let { id ->
                    val section = task.itemTitle ?: sectionTitle(task)
                    Volume(VolumeId(id), section, numberOf(section))
                } }.distinctBy { it.id },
                chapters = emptyList(),
            )
            ContentType.ANIME -> {
                val episodes = local.mapNotNull { task ->
                    val lineId = task.groupId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val episodeId = task.itemId ?: return@mapNotNull null
                    val section = task.itemTitle ?: sectionTitle(task)
                    Episode(EpisodeId(episodeId), SeasonId(lineId), section, numberOf(section))
                }.distinctBy { it.id }
                val lines = episodes.map { it.seasonId }.distinct().map { Season(it, "已下载线路") }
                ContentStructure.Anime(lines, episodes)
            }
        }
        return WorkDetail(summary, status = WorkStatus.UNKNOWN, structure = structure)
    }

    private fun completedTasks(contentId: ContentId, tasks: List<DownloadTask>): List<DownloadTask> = tasks.filter {
        it.contentId == contentId.value && it.status == DownloadStatus.COMPLETED &&
            !it.outputPath.isNullOrBlank() && !it.itemId.isNullOrBlank()
    }

    private fun sectionTitle(task: DownloadTask): String = task.contentTitle.substringAfterLast(" - ").ifBlank { "已下载内容" }

    private fun numberOf(title: String): Int? = Regex("(\\d+)").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
}
