package com.copyacgn.data

import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.repository.InMemoryLibraryRepository
import com.copyacgn.data.repository.InMemoryProgressRepository
import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.provider.ProviderRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class OfflineLibraryFlowTest {
    @Test
    fun userCanBrowseAddToLibraryAndRestoreProgressWithoutNetwork() = runTest {
        val provider = MockProvider()
        val catalog = ProviderCatalogRepository(ProviderRegistry(listOf(provider)))
        val library = InMemoryLibraryRepository()
        val progress = InMemoryProgressRepository()

        val summary = catalog.search(provider.descriptor.id, "moonlit").items.single()
        val detail = catalog.workDetail(provider.descriptor.id, summary.id)
        library.add(LibraryEntry(summary.id, addedAtEpochMs = 1_000))

        val saved = ReadingProgress(
            contentId = summary.id,
            updatedAtEpochMs = 2_000,
            payload = ProgressPayload.Novel(
                chapterId = ChapterId("novel-chapter-2"),
                contentAnchor = "paragraph:missing-page-12",
                characterOffset = 26,
            ),
        )
        assertTrue(progress.save(saved))

        val restoredLibrary = library.observeEntries().first()
        val restoredProgress = progress.get(summary.id)
        assertEquals(listOf(summary.id), restoredLibrary.map { it.contentId })
        assertEquals(2, detail.structure.chapters.size)
        assertEquals(saved, restoredProgress)
    }
}
