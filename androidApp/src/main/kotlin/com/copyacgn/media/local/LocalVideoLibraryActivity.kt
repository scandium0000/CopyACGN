// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CopyACGN Contributors
package com.copyacgn.media.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class LocalVideoLibraryActivity : ComponentActivity() {
    companion object {
        const val EXTRA_DOWNLOAD_FILE = "com.copyacgn.extra.DOWNLOAD_FILE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val initialUri = intent.getStringExtra(EXTRA_DOWNLOAD_FILE)?.let { raw ->
            runCatching {
                val root = com.copyacgn.download.CopyDownloadManager.outputRoot(this).canonicalFile
                val file = java.io.File(raw).canonicalFile
                require(file.path.startsWith(root.path + java.io.File.separator) && file.isFile)
                val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.downloadfiles", file)
                val store = LocalVideoStore(this)
                store.addOrUpdate(uri.toString(), file.name, "video/mp4", file.length())
                uri.toString()
            }.getOrElse {
                android.widget.Toast.makeText(this, "下载视频路径无效或不在应用下载目录内。", android.widget.Toast.LENGTH_LONG).show()
                null
            }
        }
        setContent {
            MaterialTheme {
                LocalVideoLibraryApp(activity = this, onClose = { finish() }, initialUri = initialUri)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalVideoLibraryApp(
    activity: ComponentActivity,
    onClose: () -> Unit,
    initialUri: String? = null,
) {
    val store = remember(activity) { LocalVideoStore(activity) }
    var entries by remember { mutableStateOf(store.entries()) }
    var selected by remember { mutableStateOf<LocalVideoEntry?>(initialUri?.let { uri -> entries.firstOrNull { it.uri == uri } }) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingRemoval by remember { mutableStateOf<LocalVideoEntry?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            var added = 0
            var failed = 0
            uris.forEach { uri ->
                var persistedGrant = false
                try {
                    val alreadyHasReadGrant = activity.contentResolver.persistedUriPermissions.any {
                        it.uri == uri && it.isReadPermission
                    }
                    if (!alreadyHasReadGrant) {
                        activity.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                        persistedGrant = true
                    }
                    val metadata = queryVideoMetadata(activity, uri)
                    store.addOrUpdate(
                        uri = uri.toString(),
                        displayName = metadata.displayName,
                        mimeType = metadata.mimeType,
                        sizeBytes = metadata.sizeBytes,
                    )
                    added++
                } catch (_: Exception) {
                    if (persistedGrant) runCatching {
                        activity.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    failed++
                }
            }
            entries = store.entries()
            message = when {
                failed == 0 -> "已添加或更新 $added 个视频。"
                added == 0 -> "无法保存所选文件的持续读取授权，请从设备文件中重新选择。"
                else -> "已添加 $added 个视频；另有 $failed 个文件无法读取或保存授权。"
            }
        }
    }

    BackHandler(enabled = selected != null) {
        selected = null
        entries = store.entries()
    }

    val current = selected
    if (current != null) {
        LocalVideoPlayerScreen(
            entry = current,
            store = store,
            onBack = {
                selected = null
                entries = store.entries()
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("本地视频") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { picker.launch(arrayOf("video/*")) }) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text("添加")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { picker.launch(arrayOf("video/*")) }) {
                Icon(Icons.Rounded.Add, contentDescription = "选择视频文件")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            message?.let {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(it, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("还没有添加视频", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "从设备中选择视频文件。添加只会保存文件引用和播放进度，不会复制或上传原文件。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { picker.launch(arrayOf("video/*")) }) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Text("选择视频文件")
                        }
                    }
                }
            } else {
                Text("共 ${entries.size} 个视频", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(entries, key = { it.uri }) { entry ->
                        LocalVideoRow(
                            entry = entry,
                            onOpen = { selected = entry; message = null },
                            onRemove = { pendingRemoval = entry },
                        )
                    }
                }
            }
        }
    }

    pendingRemoval?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("从列表移除？") },
            text = { Text("只会移除 CopyACGN 中的记录和文件读取授权，不会删除原视频。") },
            confirmButton = {
                TextButton(onClick = {
                    store.remove(entry.uri)
                    runCatching {
                        activity.contentResolver.releasePersistableUriPermission(
                            Uri.parse(entry.uri),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    entries = store.entries()
                    pendingRemoval = null
                }) { Text("移除") }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun LocalVideoRow(
    entry: LocalVideoEntry,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("▶", style = MaterialTheme.typography.titleLarge)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.displayName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        entry.completed -> "已播放完成 · 点击从头播放"
                        entry.positionMs > 0L -> "继续播放 · ${formatTime(entry.positionMs)}${entry.durationMs?.let { " / ${formatTime(it)}" }.orEmpty()}"
                        else -> "尚未播放 · ${formatBytes(entry.sizeBytes)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRemove) {
                Text("移除", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LocalVideoPlayerScreen(
    entry: LocalVideoEntry,
    store: LocalVideoStore,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var playbackError by remember(entry.uri) { mutableStateOf<String?>(null) }
    val player = remember(entry.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(entry.uri)))
            if (!entry.completed && entry.positionMs > 0L) seekTo(entry.positionMs)
            playWhenReady = true
            prepare()
        }
    }
    val resumeAfterLifecyclePause = remember(player) { mutableStateOf(false) }

    DisposableEffect(player, entry.uri) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "此文件无法播放。请检查文件是否完整，以及设备是否支持其中的编码格式。"
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    store.updateProgress(entry.uri, 0L, duration, completed = true)
                }
            }
        }
        player.addListener(listener)
        onDispose {
            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            if (player.playbackState == Player.STATE_ENDED) {
                store.updateProgress(entry.uri, 0L, duration, completed = true)
            } else {
                store.updateProgress(entry.uri, player.currentPosition.coerceAtLeast(0L), duration)
            }
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(player, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    resumeAfterLifecyclePause.value = player.playWhenReady && player.playbackState != Player.STATE_ENDED
                    val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    store.updateProgress(entry.uri, player.currentPosition.coerceAtLeast(0L), duration)
                    player.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (resumeAfterLifecyclePause.value && player.playbackState != Player.STATE_ENDED) player.play()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(player, entry.uri) {
        while (isActive) {
            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            if (player.playbackState == Player.STATE_ENDED) {
                store.updateProgress(entry.uri, 0L, duration, completed = true)
            } else {
                store.updateProgress(entry.uri, player.currentPosition.coerceAtLeast(0L), duration)
            }
            delay(3_000L)
        }
    }

    BackHandler(onBack = onBack)
    val safeTopInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    useController = true
                    controllerAutoShow = true
                    controllerShowTimeoutMs = 3_000
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    keepScreenOn = true
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = safeTopInset + 8.dp, end = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回视频列表", tint = Color.White)
            }
            Text(entry.displayName, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        }
        playbackError?.let { error ->
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(error, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

private data class VideoMetadata(
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long?,
)

private fun queryVideoMetadata(context: Context, uri: Uri): VideoMetadata {
    val resolver = context.contentResolver
    val reportedMimeType = resolver.getType(uri)
    val mimeType = when {
        reportedMimeType == null -> "video/*"
        reportedMimeType.startsWith("video/") -> reportedMimeType
        reportedMimeType == "application/octet-stream" -> "video/*"
        else -> throw IllegalArgumentException("Selected document is not a video.")
    }
    var displayName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "视频文件"
    var sizeBytes: Long? = null
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { result ->
        if (result.moveToFirst()) {
            val nameIndex = result.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0) result.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let { displayName = it }
            val sizeIndex = result.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIndex >= 0 && !result.isNull(sizeIndex)) result.getLong(sizeIndex).takeIf { it >= 0L }?.let { sizeBytes = it }
        }
    }
    return VideoMetadata(displayName, mimeType, sizeBytes)
}

private data class LocalVideoEntry(
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long?,
    val addedAtEpochMs: Long,
    val lastPlayedAtEpochMs: Long = 0L,
    val positionMs: Long = 0L,
    val durationMs: Long? = null,
    val completed: Boolean = false,
)

private class LocalVideoStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun entries(): List<LocalVideoEntry> = synchronized(lock) {
        readLocked().sortedWith(
            compareByDescending<LocalVideoEntry> { maxOf(it.lastPlayedAtEpochMs, it.addedAtEpochMs) }
                .thenBy { it.displayName.lowercase(Locale.ROOT) },
        )
    }

    fun addOrUpdate(uri: String, displayName: String, mimeType: String, sizeBytes: Long?) = synchronized(lock) {
        val current = readLocked().associateBy { it.uri }
        val existing = current[uri]
        val updated = if (existing == null) {
            LocalVideoEntry(uri, displayName, mimeType, sizeBytes, System.currentTimeMillis())
        } else {
            existing.copy(displayName = displayName, mimeType = mimeType, sizeBytes = sizeBytes)
        }
        writeLocked(current.values.filterNot { it.uri == uri } + updated)
    }

    fun updateProgress(uri: String, positionMs: Long, durationMs: Long?, completed: Boolean = false) = synchronized(lock) {
        val current = readLocked()
        if (current.none { it.uri == uri }) return@synchronized
        val updated = current.map { entry ->
            if (entry.uri != uri) entry else entry.copy(
                lastPlayedAtEpochMs = System.currentTimeMillis(),
                positionMs = if (completed) 0L else positionMs.coerceAtLeast(0L),
                durationMs = durationMs ?: entry.durationMs,
                completed = completed,
            )
        }
        writeLocked(updated)
    }

    fun remove(uri: String) = synchronized(lock) {
        writeLocked(readLocked().filterNot { it.uri == uri })
    }

    private fun readLocked(): List<LocalVideoEntry> {
        val raw = preferences.getString(STORAGE_KEY, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val uri = item.optString("uri").takeIf { it.isNotBlank() } ?: continue
                    val name = item.optString("displayName").takeIf { it.isNotBlank() } ?: "视频文件"
                    val mime = item.optString("mimeType").takeIf { it.isNotBlank() } ?: "video/*"
                    val size = item.optLong("sizeBytes", -1L).takeIf { it >= 0L }
                    val duration = item.optLong("durationMs", -1L).takeIf { it > 0L }
                    add(
                        LocalVideoEntry(
                            uri = uri,
                            displayName = name,
                            mimeType = mime,
                            sizeBytes = size,
                            addedAtEpochMs = item.optLong("addedAtEpochMs", 0L).coerceAtLeast(0L),
                            lastPlayedAtEpochMs = item.optLong("lastPlayedAtEpochMs", 0L).coerceAtLeast(0L),
                            positionMs = item.optLong("positionMs", 0L).coerceAtLeast(0L),
                            durationMs = duration,
                            completed = item.optBoolean("completed", false),
                        ),
                    )
                }
            }.distinctBy { it.uri }
        } catch (_: Exception) {
            val backupKey = "$STORAGE_KEY.corrupt-backup"
            if (preferences.getString(backupKey, null) == null) {
                preferences.edit().putString(backupKey, raw).apply()
            }
            emptyList()
        }
    }

    private fun writeLocked(entries: List<LocalVideoEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("uri", entry.uri)
                    .put("displayName", entry.displayName)
                    .put("mimeType", entry.mimeType)
                    .put("sizeBytes", entry.sizeBytes ?: JSONObject.NULL)
                    .put("addedAtEpochMs", entry.addedAtEpochMs)
                    .put("lastPlayedAtEpochMs", entry.lastPlayedAtEpochMs)
                    .put("positionMs", entry.positionMs)
                    .put("durationMs", entry.durationMs ?: JSONObject.NULL)
                    .put("completed", entry.completed),
            )
        }
        preferences.edit().putString(STORAGE_KEY, array.toString()).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "copyacgn.local.video.library"
        const val STORAGE_KEY = "entries.v1"
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1_000L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    else "%d:%02d".format(Locale.ROOT, minutes, seconds)
}

private fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return "大小未知"
    val mib = bytes / (1024.0 * 1024.0)
    return if (mib >= 1024.0) "%.2f GB".format(Locale.ROOT, mib / 1024.0)
    else if (mib >= 1.0) "%.1f MB".format(Locale.ROOT, mib)
    else "%.0f KB".format(Locale.ROOT, bytes / 1024.0)
}
