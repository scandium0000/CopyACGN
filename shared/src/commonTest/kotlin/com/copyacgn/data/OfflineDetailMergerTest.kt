// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data

import com.copyacgn.data.repository.OfflineDetailMerger
import com.copyacgn.domain.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class OfflineDetailMergerTest {
    @Test
    fun offlineDetailContainsOnlyCompletedLocalSectionsAndMergesIntoRemote() {
        val contentId = ContentId("copymanga:manga:offline-test")
        val tasks = listOf(
            DownloadTask(
                id = "offline-completed", contentId = contentId.value,
                contentTitle = "Offline Work - 第 2 话", contentType = DownloadContentType.MANGA,
                sourceId = "copymanga", outputFormat = DownloadFormat.CBZ,
                status = DownloadStatus.COMPLETED, outputPath = "/downloads/chapter.cbz",
                itemId = "chapter-2", itemTitle = "第 2 话", createdAtEpochMs = 1L,
            ),
            DownloadTask(
                id = "offline-active", contentId = contentId.value,
                contentTitle = "Offline Work - 第 3 话", contentType = DownloadContentType.MANGA,
                sourceId = "copymanga", outputFormat = DownloadFormat.CBZ,
                status = DownloadStatus.DOWNLOADING, itemId = "chapter-3", itemTitle = "第 3 话",
                createdAtEpochMs = 2L,
            ),
        )
        val local = OfflineDetailMerger.fromDownloads(contentId, tasks)
        assertNotNull(local)
        assertEquals(ContentOrigin.LOCAL, local.summary.origin)
        assertEquals("Offline Work", local.summary.title)
        assertEquals(listOf("chapter-2"), (local.structure as ContentStructure.Manga).chapters.map { it.id.value })

        val remote = WorkDetail(
            summary = WorkSummary(contentId, ContentType.MANGA, title = "Offline Work"),
            structure = ContentStructure.Manga(chapters = listOf(Chapter(ChapterId("chapter-1"), "第 1 话"))),
        )
        val merged = OfflineDetailMerger.merge(remote, tasks)
        assertEquals(listOf("chapter-1", "chapter-2"), (merged.structure as ContentStructure.Manga).chapters.map { it.id.value })
    }
}
