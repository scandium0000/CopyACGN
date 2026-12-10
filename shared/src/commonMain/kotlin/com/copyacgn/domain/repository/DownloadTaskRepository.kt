package com.copyacgn.domain.repository

import com.copyacgn.domain.model.DownloadTask
import kotlinx.coroutines.flow.Flow

interface DownloadTaskRepository {
    fun observeTasks(): Flow<List<DownloadTask>>
    suspend fun upsert(task: DownloadTask)
    suspend fun remove(taskId: String)
}
