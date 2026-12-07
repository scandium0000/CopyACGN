package com.copyacgn.data.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.repository.LibraryRepository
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
 * Persists the user's shelf in the platform's local key-value store.
 *
 * The supplied Settings instance is platform-backed in the app and can be
 * replaced by MapSettings in common tests.
 */
class SettingsLibraryRepository(
    private val settings: Settings,
    private val storageKey: String = DEFAULT_STORAGE_KEY,
) : LibraryRepository {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val entries = MutableStateFlow(readEntries())

    override fun observeEntries(): Flow<List<LibraryEntry>> = entries.map { values ->
        values.values.sortedWith(
            compareByDescending<LibraryEntry> { it.pinned }
                .thenByDescending { it.addedAtEpochMs }
                .thenBy { it.contentId.value },
        )
    }

    override suspend fun add(entry: LibraryEntry) {
        mutex.withLock {
            val existing = entries.value[entry.contentId]
            val stored = if (existing == null) {
                entry
            } else {
                // Preserve the original timestamp and pin state while enriching
                // older entries that may not yet have a saved summary.
                existing.copy(summary = entry.summary ?: existing.summary)
            }
            val updated = entries.value + (entry.contentId to stored)
            persist(updated)
            entries.value = updated
        }
    }

    override suspend fun remove(contentId: ContentId) {
        mutex.withLock {
            val updated = entries.value - contentId
            persist(updated)
            entries.value = updated
        }
    }

    override suspend fun setPinned(contentId: ContentId, pinned: Boolean): Boolean =
        mutex.withLock {
            val existing = entries.value[contentId] ?: return@withLock false
            val updated = entries.value + (contentId to existing.copy(pinned = pinned))
            persist(updated)
            entries.value = updated
            true
        }

    override suspend fun contains(contentId: ContentId): Boolean = mutex.withLock {
        entries.value.containsKey(contentId)
    }

    private fun readEntries(): Map<ContentId, LibraryEntry> {
        val raw = settings.getStringOrNull(storageKey) ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()

        val decoded = runCatching {
            json.decodeFromString<List<LibraryEntry>>(raw)
        }.getOrElse {
            // Preserve unreadable user data before a later write replaces the primary value.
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

    private fun persist(values: Map<ContentId, LibraryEntry>) {
        val ordered = values.values.sortedWith(
            compareByDescending<LibraryEntry> { it.pinned }
                .thenByDescending { it.addedAtEpochMs }
                .thenBy { it.contentId.value },
        )
        settings.putString(storageKey, json.encodeToString(ordered))
    }

    private companion object {
        const val DEFAULT_STORAGE_KEY = "copyacgn.library.entries.v1"
    }
}
