package com.copyacgn.data.repository

import com.copyacgn.domain.model.BrowseHistoryEntry
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.repository.BrowseHistoryRepository
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SettingsBrowseHistoryRepository(
    private val settings: Settings,
    private val storageKey: String = "copyacgn.browse.history.v1",
    private val maxEntries: Int = 200,
) : BrowseHistoryRepository {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val entries = MutableStateFlow(readEntries())

    override fun observeEntries(): Flow<List<BrowseHistoryEntry>> = entries.map { it.values.sortedByDescending(BrowseHistoryEntry::visitedAtEpochMs) }

    override suspend fun record(entry: BrowseHistoryEntry) = mutex.withLock {
        val updated = (entries.value + (entry.summary.id to entry)).values
            .sortedByDescending(BrowseHistoryEntry::visitedAtEpochMs).take(maxEntries)
            .associateBy { it.summary.id }
        persist(updated)
        entries.value = updated
    }

    override suspend fun remove(contentId: ContentId) = mutex.withLock {
        val updated = entries.value - contentId
        persist(updated)
        entries.value = updated
    }

    override suspend fun clear() = mutex.withLock {
        persist(emptyMap())
        entries.value = emptyMap()
    }

    private fun readEntries(): Map<ContentId, BrowseHistoryEntry> {
        val raw = settings.getStringOrNull(storageKey)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching { json.decodeFromString<List<BrowseHistoryEntry>>(raw).associateBy { it.summary.id } }
            .getOrElse {
                val backup = "$storageKey.corrupt-backup"
                if (settings.getStringOrNull(backup) == null) runCatching { settings.putString(backup, raw) }
                emptyMap()
            }
    }

    private fun persist(values: Map<ContentId, BrowseHistoryEntry>) {
        settings.putString(storageKey, json.encodeToString(values.values.sortedByDescending(BrowseHistoryEntry::visitedAtEpochMs)))
    }
}
