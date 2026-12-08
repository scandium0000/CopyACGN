package com.copyacgn.data

import com.copyacgn.data.repository.SettingsLibraryRepository
import com.copyacgn.data.repository.SettingsProgressRepository
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.WorkSummary
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class SettingsUserDataRepositoryTest {
    @Test
    fun libraryEntryAndAnimeSummarySurviveRepositoryRecreation() = runTest {
        val settings = MapSettings(mutableMapOf())
        val anime = WorkSummary(
            id = ContentId("yinghua:anime-42"),
            type = ContentType.ANIME,
            title = "Persistence Test Anime",
            coverUrl = "https://example.test/anime-cover.jpg",
        )

        val firstRepository = SettingsLibraryRepository(settings)
        firstRepository.add(
            LibraryEntry(
                contentId = anime.id,
                addedAtEpochMs = 1_700_000_000_000,
                summary = anime,
            ),
        )
        assertTrue(firstRepository.setPinned(anime.id, pinned = true))

        // A fresh repository instance must reconstruct its state from Settings.
        val recreatedRepository = SettingsLibraryRepository(settings)
        val restored = recreatedRepository.observeEntries().first().single()

        assertEquals(anime.id, restored.contentId)
        assertEquals(anime, restored.summary)
        assertEquals(1_700_000_000_000, restored.addedAtEpochMs)
        assertTrue(restored.pinned)
    }

    @Test
    fun readingProgressSurvivesRepositoryRecreation() = runTest {
        val settings = MapSettings(mutableMapOf())
        val saved = ReadingProgress(
            contentId = ContentId("copymanga:progress-42"),
            updatedAtEpochMs = 1_700_000_000_500,
            payload = ProgressPayload.Manga(
                chapterId = ChapterId("chapter-3"),
                pageId = "page-8",
                pageIndex = 7,
                scrollOffset = 120,
                scrollOffsetFraction = 0.35f,
            ),
        )

        val firstRepository = SettingsProgressRepository(settings)
        assertTrue(firstRepository.save(saved))

        val recreatedRepository = SettingsProgressRepository(settings)
        assertEquals(saved, recreatedRepository.get(saved.contentId))
        assertEquals(listOf(saved), recreatedRepository.observeAll().first())
    }

    @Test
    fun unreadableLibraryDataIsBackedUpBeforeTheNextWrite() = runTest {
        val corrupt = "{not-valid-json"
        val settings = MapSettings(mutableMapOf<String, Any>("copyacgn.library.entries.v1" to corrupt))
        val repository = SettingsLibraryRepository(settings)
        val work = WorkSummary(
            id = ContentId("yinghua:anime-backup-test"),
            type = ContentType.ANIME,
            title = "Backup Test Anime",
        )

        repository.add(LibraryEntry(work.id, addedAtEpochMs = 10, summary = work))

        assertEquals(corrupt, settings.getStringOrNull("copyacgn.library.entries.v1.corrupt-backup"))
        assertEquals(work.id, repository.observeEntries().first().single().contentId)
    }
}
