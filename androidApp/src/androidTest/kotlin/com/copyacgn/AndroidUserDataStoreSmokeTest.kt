// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copyacgn.data.AndroidUserDataStore
import com.copyacgn.domain.model.BrowseHistoryEntry
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.WorkSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidUserDataStoreSmokeTest {
    @Test
    fun sqliteRepositoriesRoundTripAndCreateDatabase() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = AndroidUserDataStore.get(context)
        val contentId = ContentId("r11-sqlite-${UUID.randomUUID()}")
        val now = System.currentTimeMillis().coerceAtLeast(1L)
        val summary = WorkSummary(contentId, ContentType.MANGA, title = "R11 SQLite smoke")

        store.libraryRepository.add(LibraryEntry(contentId, now, summary = summary))
        assertTrue(store.libraryRepository.contains(contentId))

        store.browseHistoryRepository.record(BrowseHistoryEntry(summary, now + 1L))
        assertEquals(contentId, store.browseHistoryRepository.observeEntries().first().first { it.summary.id == contentId }.summary.id)

        val progress = ReadingProgress(
            contentId = contentId,
            updatedAtEpochMs = now + 2L,
            payload = ProgressPayload.Manga(ChapterId("r11-chapter"), "r11-page", 0),
        )
        assertTrue(store.progressRepository.save(progress))
        assertEquals(progress, store.progressRepository.get(contentId))
        assertTrue(context.getDatabasePath("copyacgn-user-data.db").isFile)

        store.saveAnimeEpisodeProgressFromPlayer(
            contentId = contentId.value,
            seasonId = "r11-season",
            episodeId = "r11-episode-8",
            positionMs = 480_000L,
            durationMs = 1_200_000L,
            completed = false,
        )
        // Flush the app-owned IO queue through a subsequent database read.
        var episodeProgress = store.getAnimeEpisodeProgress(contentId.value, "r11-season", "r11-episode-8")
        repeat(20) {
            if (episodeProgress == null) {
                kotlinx.coroutines.delay(25L)
                episodeProgress = store.getAnimeEpisodeProgress(contentId.value, "r11-season", "r11-episode-8")
            }
        }
        assertEquals(480_000L, episodeProgress?.positionMs)
        assertEquals(1_200_000L, episodeProgress?.durationMs)

        store.progressRepository.clear(contentId)
        store.browseHistoryRepository.remove(contentId)
        store.libraryRepository.remove(contentId)
    }
}
