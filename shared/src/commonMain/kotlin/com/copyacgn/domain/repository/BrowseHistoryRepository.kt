package com.copyacgn.domain.repository

import com.copyacgn.domain.model.BrowseHistoryEntry
import com.copyacgn.domain.model.ContentId
import kotlinx.coroutines.flow.Flow

interface BrowseHistoryRepository {
    fun observeEntries(): Flow<List<BrowseHistoryEntry>>
    suspend fun record(entry: BrowseHistoryEntry)
    suspend fun remove(contentId: ContentId)
    suspend fun clear()
}
