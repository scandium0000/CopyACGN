package com.copyacgn.data.repository

import com.copyacgn.domain.model.ReaderPreferences
import com.copyacgn.domain.repository.ReaderPreferencesRepository
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SettingsReaderPreferencesRepository(
    private val settings: Settings,
    private val storageKey: String = DEFAULT_STORAGE_KEY,
) : ReaderPreferencesRepository {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutablePreferences = MutableStateFlow(readPreferences())
    override val preferences: StateFlow<ReaderPreferences> = mutablePreferences.asStateFlow()

    override suspend fun update(transform: (ReaderPreferences) -> ReaderPreferences) {
        mutex.withLock {
            val next = transform(mutablePreferences.value)
            // Constructing ReaderPreferences validates every persisted range before write.
            settings.putString(storageKey, json.encodeToString(next))
            mutablePreferences.value = next
        }
    }

    private fun readPreferences(): ReaderPreferences {
        val raw = settings.getStringOrNull(storageKey)
        val decoded = when {
            raw.isNullOrBlank() -> ReaderPreferences()
            else -> runCatching { json.decodeFromString<ReaderPreferences>(raw) }
                .getOrElse {
                    val backupKey = "$storageKey.corrupt-backup"
                    if (settings.getStringOrNull(backupKey) == null) {
                        runCatching { settings.putString(backupKey, raw) }
                    }
                    ReaderPreferences()
                }
        }

        // One-time upgrade migration: turn the global display conversion on for existing installs.
        // The marker prevents overriding a user's later choice to turn it off.
        val migrationKey = "$storageKey.global-t2s-default-v1"
        if (settings.getStringOrNull(migrationKey) != "done") {
            val migrated = decoded.copy(convertTraditionalToSimplified = true)
            settings.putString(storageKey, json.encodeToString(migrated))
            settings.putString(migrationKey, "done")
            return migrated
        }
        return decoded
    }

    private companion object {
        const val DEFAULT_STORAGE_KEY = "copyacgn.reader.preferences.v1"
    }
}

class InMemoryReaderPreferencesRepository(
    initial: ReaderPreferences = ReaderPreferences(),
) : ReaderPreferencesRepository {
    private val mutex = Mutex()
    private val mutablePreferences = MutableStateFlow(initial)
    override val preferences: StateFlow<ReaderPreferences> = mutablePreferences.asStateFlow()

    override suspend fun update(transform: (ReaderPreferences) -> ReaderPreferences) {
        mutex.withLock { mutablePreferences.value = transform(mutablePreferences.value) }
    }
}
