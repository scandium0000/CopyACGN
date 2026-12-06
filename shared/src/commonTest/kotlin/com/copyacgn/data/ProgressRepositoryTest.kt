package com.copyacgn.data

import com.copyacgn.data.provider.MockCatalogFixture
import com.copyacgn.data.repository.InMemoryProgressRepository
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.SeasonId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class ProgressRepositoryTest {
    private val repository = InMemoryProgressRepository()

    @Test
    fun mangaProgressRestoresStablePageAnchor() = runTest {
        val contentId = MockCatalogFixture.manga.summary.id
        val progress = ReadingProgress(
            contentId = contentId,
            updatedAtEpochMs = 100,
            payload = ProgressPayload.Manga(
                chapterId = ChapterId("manga-chapter-2"),
                pageId = "manga-chapter-2-page-08",
                pageIndex = 7,
                scrollOffset = 420,
            ),
        )

        assertTrue(repository.save(progress))
        assertEquals(progress, repository.get(contentId))
        assertEquals(progress, repository.observeProgress(contentId).first())
    }

    @Test
    fun staleProgressCannotOverwriteNewerProgress() = runTest {
        val contentId = MockCatalogFixture.lightNovel.summary.id
        val newer = novelProgress(contentId = contentId, timestamp = 200, anchor = "paragraph:new")
        val older = novelProgress(contentId = contentId, timestamp = 100, anchor = "paragraph:old")

        assertTrue(repository.save(newer))
        assertFalse(repository.save(older))
        assertEquals(newer, repository.get(contentId))
        assertTrue(repository.save(newer))
    }

    @Test
    fun animeProgressRoundTripsThroughRepositoryAndCanBeCleared() = runTest {
        val contentId = MockCatalogFixture.anime.summary.id
        val progress = ReadingProgress(
            contentId = contentId,
            updatedAtEpochMs = 300,
            payload = ProgressPayload.Anime(
                seasonId = SeasonId("anime-season-1"),
                episodeId = EpisodeId("anime-episode-1"),
                positionMs = 125_000,
                durationMs = 1_440_000,
            ),
        )

        repository.save(progress)
        assertEquals(listOf(progress), repository.observeAll().first())
        assertTrue(repository.clear(contentId))
        assertNull(repository.get(contentId))
        assertFalse(repository.clear(contentId))
    }

    private fun novelProgress(
        contentId: com.copyacgn.domain.model.ContentId,
        timestamp: Long,
        anchor: String,
    ) = ReadingProgress(
        contentId = contentId,
        updatedAtEpochMs = timestamp,
        payload = ProgressPayload.Novel(
            chapterId = ChapterId("novel-chapter-1"),
            contentAnchor = anchor,
            characterOffset = 5,
        ),
    )
}
