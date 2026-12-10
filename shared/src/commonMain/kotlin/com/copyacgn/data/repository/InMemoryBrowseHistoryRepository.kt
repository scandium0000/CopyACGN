package com.copyacgn.data.repository

import com.copyacgn.domain.model.BrowseHistoryEntry
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.repository.BrowseHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryBrowseHistoryRepository : BrowseHistoryRepository {
    private val mutex = Mutex()
    private val entries = MutableStateFlow<Map<ContentId, BrowseHistoryEntry>>(emptyMap())
    override fun observeEntries(): Flow<List<BrowseHistoryEntry>> = entries.map { it.values.sortedByDescending(BrowseHistoryEntry::visitedAtEpochMs) }
    override suspend fun record(entry: BrowseHistoryEntry) = mutex.withLock { entries.value = entries.value + (entry.summary.id to entry) }
    override suspend fun remove(contentId: ContentId) = mutex.withLock { entries.value = entries.value - contentId }
    override suspend fun clear() = mutex.withLock { entries.value = emptyMap() }
}
