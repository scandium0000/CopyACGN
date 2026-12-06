package com.copyacgn.data

import com.copyacgn.data.provider.MockCatalogFixture
import com.copyacgn.data.repository.InMemoryLibraryRepository
import com.copyacgn.domain.model.LibraryEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class LibraryRepositoryTest {
    @Test
    fun addIsIdempotentAndPinnedEntriesSortFirst() = runTest {
        val repository = InMemoryLibraryRepository()
        val manga = MockCatalogFixture.manga.summary.id
        val novel = MockCatalogFixture.lightNovel.summary.id

        repository.add(LibraryEntry(manga, addedAtEpochMs = 100))
        repository.add(LibraryEntry(manga, addedAtEpochMs = 999))
        repository.add(LibraryEntry(novel, addedAtEpochMs = 200))
        assertTrue(repository.setPinned(manga, pinned = true))

        val entries = repository.observeEntries().first()
        assertEquals(listOf(manga, novel), entries.map { it.contentId })
        assertEquals(100, entries.first().addedAtEpochMs)
        assertTrue(repository.contains(manga))

        repository.remove(manga)
        assertFalse(repository.contains(manga))
        assertEquals(listOf(novel), repository.observeEntries().first().map { it.contentId })
    }

    @Test
    fun pinningUnknownWorkReturnsFalse() = runTest {
        val repository = InMemoryLibraryRepository()
        assertFalse(repository.setPinned(MockCatalogFixture.anime.summary.id, true))
    }
}
