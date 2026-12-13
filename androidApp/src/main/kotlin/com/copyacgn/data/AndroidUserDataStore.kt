// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.copyacgn.domain.model.BrowseHistoryEntry
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.repository.BrowseHistoryRepository
import com.copyacgn.domain.repository.LibraryRepository
import com.copyacgn.domain.repository.ProgressRepository
import com.russhwolf.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class AnimeEpisodeProgressRecord(
    val positionMs: Long,
    val durationMs: Long?,
    val completed: Boolean,
    val updatedAtEpochMs: Long,
)

/** Android's durable user-data database. Legacy Settings values are retained after migration. */
internal class AndroidUserDataStore private constructor(context: Context) {
    private val database = CopyAcgnUserDatabase(context.applicationContext, Settings())
    val libraryRepository: LibraryRepository = SqliteLibraryRepository(database)
    val browseHistoryRepository: BrowseHistoryRepository = SqliteBrowseHistoryRepository(database)
    val progressRepository: ProgressRepository = SqliteProgressRepository(database)
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Player checkpoints survive Activity teardown because this scope belongs to the app process. */
    fun saveProgressFromPlayer(progress: ReadingProgress) {
        persistenceScope.launch { progressRepository.save(progress) }
    }

    suspend fun getAnimeEpisodeProgress(
        contentId: String,
        seasonId: String,
        episodeId: String,
    ): AnimeEpisodeProgressRecord? = withContext(Dispatchers.IO) {
        database.readAnimeEpisodeProgress(contentId, seasonId, episodeId)
    }

    suspend fun saveAnimeEpisodeProgress(
        contentId: String,
        seasonId: String,
        episodeId: String,
        positionMs: Long,
        durationMs: Long?,
        completed: Boolean,
    ) = withContext(Dispatchers.IO) {
        database.writeAnimeEpisodeProgress(
            contentId, seasonId, episodeId, positionMs, durationMs, completed,
            System.currentTimeMillis().coerceAtLeast(0L),
        )
    }

    fun saveAnimeEpisodeProgressFromPlayer(
        contentId: String,
        seasonId: String,
        episodeId: String,
        positionMs: Long,
        durationMs: Long?,
        completed: Boolean,
    ) {
        persistenceScope.launch {
            database.writeAnimeEpisodeProgress(
                contentId = contentId,
                seasonId = seasonId,
                episodeId = episodeId,
                positionMs = positionMs,
                durationMs = durationMs,
                completed = completed,
                updatedAtEpochMs = System.currentTimeMillis().coerceAtLeast(0L),
            )
        }
    }

    companion object {
        @Volatile private var instance: AndroidUserDataStore? = null
        fun get(context: Context): AndroidUserDataStore = instance ?: synchronized(this) {
            instance ?: AndroidUserDataStore(context).also { instance = it }
        }
    }
}

private class CopyAcgnUserDatabase(
    context: Context,
    private val legacySettings: Settings,
) : SQLiteOpenHelper(context, "copyacgn-user-data.db", null, 2) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE library (content_id TEXT PRIMARY KEY NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE browse_history (content_id TEXT PRIMARY KEY NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE progress (content_id TEXT PRIMARY KEY NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE metadata (name TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        createAnimeEpisodeProgressTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createAnimeEpisodeProgressTable(db)
    }

    private fun createAnimeEpisodeProgressTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS anime_episode_progress (" +
                "content_id TEXT NOT NULL, season_id TEXT NOT NULL, episode_id TEXT NOT NULL, " +
                "position_ms INTEGER NOT NULL, duration_ms INTEGER, completed INTEGER NOT NULL, updated_at_ms INTEGER NOT NULL, " +
                "PRIMARY KEY(content_id, season_id, episode_id))",
        )
    }

    fun readAnimeEpisodeProgress(contentId: String, seasonId: String, episodeId: String): AnimeEpisodeProgressRecord? =
        readableDatabase.query(
            "anime_episode_progress",
            arrayOf("position_ms", "duration_ms", "completed", "updated_at_ms"),
            "content_id = ? AND season_id = ? AND episode_id = ?",
            arrayOf(contentId, seasonId, episodeId), null, null, null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) null else AnimeEpisodeProgressRecord(
                positionMs = cursor.getLong(0).coerceAtLeast(0L),
                durationMs = if (cursor.isNull(1)) null else cursor.getLong(1).takeIf { it > 0L },
                completed = cursor.getInt(2) != 0,
                updatedAtEpochMs = cursor.getLong(3).coerceAtLeast(0L),
            )
        }

    fun writeAnimeEpisodeProgress(
        contentId: String,
        seasonId: String,
        episodeId: String,
        positionMs: Long,
        durationMs: Long?,
        completed: Boolean,
        updatedAtEpochMs: Long,
    ) {
        require(contentId.isNotBlank() && seasonId.isNotBlank() && episodeId.isNotBlank())
        val values = ContentValues().apply {
            put("content_id", contentId)
            put("season_id", seasonId)
            put("episode_id", episodeId)
            put("position_ms", positionMs.coerceAtLeast(0L))
            if (durationMs == null || durationMs <= 0L) putNull("duration_ms") else put("duration_ms", durationMs)
            put("completed", if (completed) 1 else 0)
            put("updated_at_ms", updatedAtEpochMs.coerceAtLeast(0L))
        }
        writableDatabase.insertWithOnConflict("anime_episode_progress", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    init { migrateLegacySettings() }

    fun readPayloads(table: String): List<String> {
        require(table in TABLES)
        val result = mutableListOf<String>()
        readableDatabase.query(table, arrayOf("payload"), null, null, null, null, null).use { cursor ->
            while (cursor.moveToNext()) result += cursor.getString(0)
        }
        return result
    }

    fun putPayload(table: String, id: String, payload: String) {
        require(table in TABLES && id.isNotBlank())
        val values = ContentValues().apply { put("content_id", id); put("payload", payload) }
        writableDatabase.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deletePayload(table: String, id: String) {
        require(table in TABLES)
        writableDatabase.delete(table, "content_id = ?", arrayOf(id))
    }

    fun replacePayloads(table: String, rows: List<Pair<String, String>>) {
        require(table in TABLES)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(table, null, null)
            rows.forEach { (id, payload) ->
                val values = ContentValues().apply { put("content_id", id); put("payload", payload) }
                db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun migrateLegacySettings() {
        val db = writableDatabase
        val migrationKeys = listOf(
            "copyacgn.library.entries.v1",
            "copyacgn.browse.history.v1",
            "copyacgn.progress.entries.v1",
            "copyacgn.offline.progress.entries.v1",
        )
        db.beginTransaction()
        try {
            migrationKeys.forEach { key ->
                if (isMigrationDone(db, key)) return@forEach
                val raw = legacySettings.getStringOrNull(key)
                if (!raw.isNullOrBlank()) {
                    try {
                        when (key) {
                            "copyacgn.library.entries.v1" -> {
                                json.decodeFromString(ListSerializer(LibraryEntry.serializer()), raw).forEach {
                                    putPayload("library", it.contentId.value, json.encodeToString(LibraryEntry.serializer(), it))
                                }
                            }
                            "copyacgn.browse.history.v1" -> {
                                json.decodeFromString(ListSerializer(BrowseHistoryEntry.serializer()), raw).forEach {
                                    putPayload("browse_history", it.summary.id.value, json.encodeToString(BrowseHistoryEntry.serializer(), it))
                                }
                            }
                            else -> {
                                json.decodeFromString(ListSerializer(ReadingProgress.serializer()), raw).forEach { progress ->
                                    val previous = readProgressPayload(progress.contentId)
                                    if (previous == null || previous.updatedAtEpochMs <= progress.updatedAtEpochMs) {
                                        putPayload("progress", progress.contentId.value, json.encodeToString(ReadingProgress.serializer(), progress))
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        // Retain unreadable legacy bytes for diagnosis/recovery instead of deleting them.
                        if (legacySettings.getStringOrNull("$key.corrupt-backup") == null) {
                            runCatching { legacySettings.putString("$key.corrupt-backup", raw) }
                        }
                    }
                }
                db.insertWithOnConflict(
                    "metadata", null,
                    ContentValues().apply { put("name", "migration:$key"); put("value", "done") },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun isMigrationDone(db: SQLiteDatabase, key: String): Boolean =
        db.query("metadata", arrayOf("value"), "name = ?", arrayOf("migration:$key"), null, null, null).use { it.moveToFirst() }

    private fun readProgressPayload(id: ContentId): ReadingProgress? = readPayloads("progress").asSequence()
        .mapNotNull { raw -> runCatching { json.decodeFromString(ReadingProgress.serializer(), raw) }.getOrNull() }
        .firstOrNull { it.contentId == id }

    companion object { private val TABLES = setOf("library", "browse_history", "progress") }
}

private class SqliteLibraryRepository(private val db: CopyAcgnUserDatabase) : LibraryRepository {
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val entries = MutableStateFlow(readEntries())

    override fun observeEntries(): Flow<List<LibraryEntry>> = entries.map { values ->
        values.values.sortedWith(compareByDescending<LibraryEntry> { it.pinned }.thenByDescending { it.addedAtEpochMs }.thenBy { it.contentId.value })
    }

    override suspend fun add(entry: LibraryEntry) = withContext(Dispatchers.IO) { synchronized(lock) {
        val old = entries.value[entry.contentId]
        val stored = if (old == null) entry else old.copy(summary = entry.summary ?: old.summary)
        db.putPayload("library", entry.contentId.value, json.encodeToString(LibraryEntry.serializer(), stored))
        entries.value = entries.value + (entry.contentId to stored)
    } }

    override suspend fun remove(contentId: ContentId) = withContext(Dispatchers.IO) { synchronized(lock) {
        db.deletePayload("library", contentId.value)
        entries.value = entries.value - contentId
    } }

    override suspend fun setPinned(contentId: ContentId, pinned: Boolean): Boolean = withContext(Dispatchers.IO) { synchronized(lock) {
        val old = entries.value[contentId] ?: return@synchronized false
        val updated = old.copy(pinned = pinned)
        db.putPayload("library", contentId.value, json.encodeToString(LibraryEntry.serializer(), updated))
        entries.value = entries.value + (contentId to updated)
        true
    } }

    override suspend fun contains(contentId: ContentId): Boolean = withContext(Dispatchers.IO) { synchronized(lock) { contentId in entries.value } }

    private fun readEntries(): Map<ContentId, LibraryEntry> = db.readPayloads("library").mapNotNull { raw ->
        runCatching { json.decodeFromString(LibraryEntry.serializer(), raw) }.getOrNull()
    }.associateBy { it.contentId }
}

private class SqliteBrowseHistoryRepository(private val db: CopyAcgnUserDatabase) : BrowseHistoryRepository {
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val entries = MutableStateFlow(readEntries())

    override fun observeEntries(): Flow<List<BrowseHistoryEntry>> = entries.map { it.values.sortedByDescending(BrowseHistoryEntry::visitedAtEpochMs) }

    override suspend fun record(entry: BrowseHistoryEntry) = withContext(Dispatchers.IO) { synchronized(lock) {
        val updated = (entries.value + (entry.summary.id to entry)).values
            .sortedByDescending(BrowseHistoryEntry::visitedAtEpochMs).take(200).associateBy { it.summary.id }
        db.replacePayloads("browse_history", updated.map { (id, value) ->
            id.value to json.encodeToString(BrowseHistoryEntry.serializer(), value)
        })
        entries.value = updated
    } }

    override suspend fun remove(contentId: ContentId) = withContext(Dispatchers.IO) { synchronized(lock) {
        db.deletePayload("browse_history", contentId.value)
        entries.value = entries.value - contentId
    } }

    override suspend fun clear() = withContext(Dispatchers.IO) { synchronized(lock) {
        db.replacePayloads("browse_history", emptyList())
        entries.value = emptyMap()
    } }

    private fun readEntries(): Map<ContentId, BrowseHistoryEntry> = db.readPayloads("browse_history").mapNotNull { raw ->
        runCatching { json.decodeFromString(BrowseHistoryEntry.serializer(), raw) }.getOrNull()
    }.associateBy { it.summary.id }
}

private class SqliteProgressRepository(private val db: CopyAcgnUserDatabase) : ProgressRepository {
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val progressState = MutableStateFlow(readProgress())

    override fun observeProgress(contentId: ContentId): Flow<ReadingProgress?> = progressState.map { it[contentId] }
    override fun observeAll(): Flow<List<ReadingProgress>> = progressState.map { it.values.sortedWith(compareByDescending<ReadingProgress> { it.updatedAtEpochMs }.thenBy { it.contentId.value }) }
    override suspend fun get(contentId: ContentId): ReadingProgress? = withContext(Dispatchers.IO) { synchronized(lock) { progressState.value[contentId] } }

    override suspend fun save(progress: ReadingProgress): Boolean = withContext(Dispatchers.IO) { synchronized(lock) {
        val current = progressState.value[progress.contentId]
        if (current == progress) return@synchronized true
        if (current != null && current.updatedAtEpochMs > progress.updatedAtEpochMs) return@synchronized false
        db.putPayload("progress", progress.contentId.value, json.encodeToString(ReadingProgress.serializer(), progress))
        progressState.value = progressState.value + (progress.contentId to progress)
        true
    } }

    override suspend fun clear(contentId: ContentId): Boolean = withContext(Dispatchers.IO) { synchronized(lock) {
        if (contentId !in progressState.value) return@synchronized false
        db.deletePayload("progress", contentId.value)
        progressState.value = progressState.value - contentId
        true
    } }

    private fun readProgress(): Map<ContentId, ReadingProgress> = db.readPayloads("progress").mapNotNull { raw ->
        runCatching { json.decodeFromString(ReadingProgress.serializer(), raw) }.getOrNull()
    }.associateBy { it.contentId }
}
