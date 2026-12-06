package com.copyacgn.domain.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.LibraryEntry
import kotlinx.coroutines.flow.Flow

interface LibraryRepository {
    fun observeEntries(): Flow<List<LibraryEntry>>

    suspend fun add(entry: LibraryEntry)

    suspend fun remove(contentId: ContentId)

    suspend fun setPinned(contentId: ContentId, pinned: Boolean): Boolean

    suspend fun contains(contentId: ContentId): Boolean
}
