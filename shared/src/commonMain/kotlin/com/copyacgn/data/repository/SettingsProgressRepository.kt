package com.copyacgn.data.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.repository.ProgressRepository
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persists reading / watching progress in the platform's local key-value store.
 */
class SettingsProgressRepository(
    private val settings: Settings,
    private val storageKey: String = DEFAULT_STORAGE_KEY,
) : ProgressRepository {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val progress = MutableStateFlow(readProgress())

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
                val updated = this.progress.value + (progress.contentId to progress)
                persist(updated)
                this.progress.value = updated
                true
            }
        }
    }

    override suspend fun clear(contentId: ContentId): Boolean = mutex.withLock {
        if (contentId !in progress.value) return@withLock false

        val updated = progress.value - contentId
        persist(updated)
        progress.value = updated
        true
    }

    private fun readProgress(): Map<ContentId, ReadingProgress> {
        val raw = settings.getStringOrNull(storageKey) ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()

        val decoded = runCatching {
            json.decodeFromString<List<ReadingProgress>>(raw)
        }.getOrElse {
            preserveCorruptBackup(raw)
            emptyList()
        }
        return decoded.associateBy { it.contentId }
    }

    private fun preserveCorruptBackup(raw: String) {
        val backupKey = "$storageKey.corrupt-backup"
        if (settings.getStringOrNull(backupKey) == null) {
            runCatching { settings.putString(backupKey, raw) }
        }
    }

    private fun persist(values: Map<ContentId, ReadingProgress>) {
        val ordered = values.values.sortedWith(
            compareByDescending<ReadingProgress> { it.updatedAtEpochMs }
                .thenBy { it.contentId.value },
        )
        settings.putString(storageKey, json.encodeToString(ordered))
    }

    private companion object {
        const val DEFAULT_STORAGE_KEY = "copyacgn.progress.entries.v1"
    }
}
