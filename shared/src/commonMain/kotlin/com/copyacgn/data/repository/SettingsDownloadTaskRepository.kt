package com.copyacgn.data.repository

import com.copyacgn.domain.model.DownloadTask
import com.copyacgn.domain.repository.DownloadTaskRepository
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persists queue metadata only; media transfer is performed by platform/source adapters. */
class SettingsDownloadTaskRepository(
    private val settings: Settings,
    private val storageKey: String = "copyacgn.download.tasks.v1",
) : DownloadTaskRepository {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val tasks = MutableStateFlow(readTasks())

    override fun observeTasks(): Flow<List<DownloadTask>> = tasks.map { values ->
        values.values.sortedWith(compareBy<DownloadTask> { it.status == com.copyacgn.domain.model.DownloadStatus.COMPLETED }.thenBy { it.createdAtEpochMs })
    }

    override suspend fun upsert(task: DownloadTask) = mutex.withLock {
        val updated = tasks.value + (task.id to task)
        persist(updated)
        tasks.value = updated
    }

    override suspend fun remove(taskId: String) = mutex.withLock {
        val updated = tasks.value - taskId
        persist(updated)
        tasks.value = updated
    }

    private fun readTasks(): Map<String, DownloadTask> {
        val raw = settings.getStringOrNull(storageKey)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching { json.decodeFromString<List<DownloadTask>>(raw).associateBy { it.id } }
            .getOrElse {
                val backup = "$storageKey.corrupt-backup"
                if (settings.getStringOrNull(backup) == null) runCatching { settings.putString(backup, raw) }
                emptyMap()
            }
    }

    private fun persist(values: Map<String, DownloadTask>) {
        settings.putString(storageKey, json.encodeToString(values.values.sortedBy { it.createdAtEpochMs }))
    }
}
