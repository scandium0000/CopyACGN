package com.copyacgn.data.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.repository.ProgressRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryProgressRepository : ProgressRepository {
    private val mutex = Mutex()
    private val progress = MutableStateFlow<Map<ContentId, ReadingProgress>>(emptyMap())

    override fun observeProgress(contentId: ContentId): Flow<ReadingProgress?> =
        progress.map { values -> values[contentId] }

    override fun observeAll(): Flow<List<ReadingProgress>> = progress.map { values ->
        values.values.sortedWith(
            compareByDescending<ReadingProgress> { it.updatedAtEpochMs }
                .thenBy { it.contentId.value },
        )
    }

    override suspend fun get(contentId: ContentId): ReadingProgress? = mutex.withLock {
        progress.value[contentId]
    }

    override suspend fun save(progress: ReadingProgress): Boolean = mutex.withLock {
        val current = this.progress.value[progress.contentId]
        when {
            current == progress -> true
            current != null && current.updatedAtEpochMs > progress.updatedAtEpochMs -> false
            else -> {
                this.progress.value = this.progress.value + (progress.contentId to progress)
                true
            }
        }
    }

    override suspend fun clear(contentId: ContentId): Boolean = mutex.withLock {
        val existed = progress.value.containsKey(contentId)
        progress.value = progress.value - contentId
        existed
    }
}
