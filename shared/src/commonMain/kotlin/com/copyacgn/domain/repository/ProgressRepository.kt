package com.copyacgn.domain.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ReadingProgress
import kotlinx.coroutines.flow.Flow

interface ProgressRepository {
    fun observeProgress(contentId: ContentId): Flow<ReadingProgress?>

    fun observeAll(): Flow<List<ReadingProgress>>

    suspend fun get(contentId: ContentId): ReadingProgress?

    /**
     * Saves progress unless a newer record already exists.
     * Returns true when the supplied value is stored or is already current.
     */
    suspend fun save(progress: ReadingProgress): Boolean

    suspend fun clear(contentId: ContentId): Boolean
}
