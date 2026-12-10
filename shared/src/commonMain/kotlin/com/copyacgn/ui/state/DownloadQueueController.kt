package com.copyacgn.ui.state

import com.copyacgn.domain.model.DownloadStatus
import com.copyacgn.domain.model.DownloadTask
import com.copyacgn.domain.repository.DownloadTaskRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Queue metadata coordinator. A platform/source worker performs actual transfers. */
class DownloadQueueController(
    private val scope: CoroutineScope,
    private val repository: DownloadTaskRepository,
    val maxConcurrentTasks: Int = 2,
) {
    private val mutableTasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = mutableTasks.asStateFlow()

    init { require(maxConcurrentTasks in 1..4); scope.launch { repository.observeTasks().collect { mutableTasks.value = it } } }

    suspend fun enqueue(task: DownloadTask) {
        require(task.status == DownloadStatus.QUEUED) { "New tasks must start queued." }
        repository.upsert(task)
    }

    @OptIn(ExperimentalTime::class)
    suspend fun start(taskId: String): Boolean {
        val current = mutableTasks.value.firstOrNull { it.id == taskId } ?: return false
        if (current.status != DownloadStatus.QUEUED) return false
        val active = mutableTasks.value.count { it.status in setOf(DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING, DownloadStatus.PACKAGING, DownloadStatus.VERIFYING) }
        if (active >= maxConcurrentTasks) return false
        repository.upsert(current.copy(status = DownloadStatus.PREPARING, updatedAtEpochMs = maxOf(Clock.System.now().toEpochMilliseconds(), current.updatedAtEpochMs)))
        return true
    }

    suspend fun markDownloading(taskId: String): Boolean = update(taskId, setOf(DownloadStatus.PREPARING), DownloadStatus.DOWNLOADING)
    suspend fun markPackaging(taskId: String): Boolean = update(taskId, setOf(DownloadStatus.DOWNLOADING), DownloadStatus.PACKAGING)
    suspend fun markVerifying(taskId: String): Boolean = update(taskId, setOf(DownloadStatus.PACKAGING), DownloadStatus.VERIFYING)

    @OptIn(ExperimentalTime::class)
    suspend fun complete(taskId: String, outputPath: String): Boolean {
        require(outputPath.isNotBlank())
        val current = mutableTasks.value.firstOrNull { it.id == taskId } ?: return false
        if (current.status != DownloadStatus.VERIFYING) return false
        repository.upsert(current.copy(status = DownloadStatus.COMPLETED, outputPath = outputPath, errorMessage = null, updatedAtEpochMs = maxOf(Clock.System.now().toEpochMilliseconds(), current.updatedAtEpochMs)))
        return true
    }

    @OptIn(ExperimentalTime::class)
    suspend fun fail(taskId: String, reason: String): Boolean {
        val current = mutableTasks.value.firstOrNull { it.id == taskId } ?: return false
        if (current.status !in setOf(DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING, DownloadStatus.PACKAGING, DownloadStatus.VERIFYING)) return false
        repository.upsert(current.copy(status = DownloadStatus.FAILED, outputPath = null, errorMessage = reason.ifBlank { "下载失败" }, updatedAtEpochMs = maxOf(Clock.System.now().toEpochMilliseconds(), current.updatedAtEpochMs)))
        return true
    }

    suspend fun pause(taskId: String): Boolean = update(taskId, setOf(DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING), DownloadStatus.PAUSED)
    suspend fun resume(taskId: String): Boolean = update(taskId, setOf(DownloadStatus.PAUSED, DownloadStatus.FAILED), DownloadStatus.QUEUED, clearError = true)
    suspend fun cancel(taskId: String): Boolean = update(taskId, setOf(DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED, DownloadStatus.FAILED), DownloadStatus.CANCELLED, clearProgress = false)
    suspend fun remove(taskId: String) { repository.remove(taskId) }

    @OptIn(ExperimentalTime::class)
    suspend fun updateProgress(taskId: String, bytes: Long, totalBytes: Long?) {
        require(bytes >= 0L && (totalBytes == null || totalBytes >= 0L))
        val current = mutableTasks.value.firstOrNull { it.id == taskId } ?: return
        if (current.status !in setOf(DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING)) return
        repository.upsert(current.copy(status = DownloadStatus.DOWNLOADING, progressBytes = bytes, totalBytes = totalBytes, updatedAtEpochMs = maxOf(Clock.System.now().toEpochMilliseconds(), current.updatedAtEpochMs)))
    }

    @OptIn(ExperimentalTime::class)
    private suspend fun update(taskId: String, allowed: Set<DownloadStatus>, next: DownloadStatus, clearError: Boolean = false, clearProgress: Boolean = false): Boolean {
        val current = mutableTasks.value.firstOrNull { it.id == taskId } ?: return false
        if (current.status !in allowed) return false
        repository.upsert(current.copy(status = next, progressBytes = if (clearProgress) 0L else current.progressBytes, errorMessage = if (clearError) null else current.errorMessage, outputPath = null, updatedAtEpochMs = maxOf(Clock.System.now().toEpochMilliseconds(), current.updatedAtEpochMs)))
        return true
    }
}
