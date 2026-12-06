package com.copyacgn.data.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.repository.LibraryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryLibraryRepository : LibraryRepository {
    private val mutex = Mutex()
    private val entries = MutableStateFlow<Map<ContentId, LibraryEntry>>(emptyMap())

    override fun observeEntries(): Flow<List<LibraryEntry>> = entries.map { values ->
        values.values.sortedWith(
            compareByDescending<LibraryEntry> { it.pinned }
                .thenByDescending { it.addedAtEpochMs }
                .thenBy { it.contentId.value },
        )
    }

    override suspend fun add(entry: LibraryEntry) {
        mutex.withLock {
            if (!entries.value.containsKey(entry.contentId)) {
                entries.value = entries.value + (entry.contentId to entry)
            }
        }
    }

    override suspend fun remove(contentId: ContentId) {
        mutex.withLock {
            entries.value = entries.value - contentId
        }
    }

    override suspend fun setPinned(contentId: ContentId, pinned: Boolean): Boolean =
        mutex.withLock {
            val existing = entries.value[contentId] ?: return@withLock false
            entries.value = entries.value + (contentId to existing.copy(pinned = pinned))
            true
        }

    override suspend fun contains(contentId: ContentId): Boolean = mutex.withLock {
        entries.value.containsKey(contentId)
    }
}
