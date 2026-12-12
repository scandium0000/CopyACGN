// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import android.content.Intent
import android.widget.Toast
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.copyacgn.domain.model.DownloadStatus
import com.copyacgn.domain.model.DownloadTask
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DownloadCenterActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { DownloadCenterScreen(onBack = ::finish) } }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun DownloadCenterScreen(onBack: () -> Unit) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val repository = remember { AndroidDownloadTaskStore.repository }
        val tasks by repository.observeTasks().collectAsState(initial = emptyList())
        var works by remember { mutableStateOf<List<WorkInfo>>(emptyList()) }
        var files by remember { mutableStateOf<List<File>>(emptyList()) }
        var loading by remember { mutableStateOf(false) }
        var fileToDelete by remember { mutableStateOf<File?>(null) }
        var pendingExport by remember { mutableStateOf<File?>(null) }
        var notice by remember { mutableStateOf<String?>(null) }
        val refreshMutex = remember { Mutex() }

        val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val source = pendingExport
            pendingExport = null
            if (uri != null && source?.isFile == true) {
                scope.launch {
                    val copied = withContext(Dispatchers.IO) {
                        runCatching {
                            contentResolver.openOutputStream(uri)?.use { output -> source.inputStream().use { it.copyTo(output) } }
                                ?: error("无法写入所选位置")
                        }.isSuccess
                    }
                    notice = if (copied) "已导出 ${source.name}" else "导出失败，请重新选择保存位置。"
                }
            }
        }

        suspend fun refresh() {
            refreshMutex.withLock {
                loading = true
                try {
                    val snapshot = withContext(Dispatchers.IO) {
                        val latestWorks = WorkManager.getInstance(this@DownloadCenterActivity)
                            .getWorkInfosByTag(CopyDownloadManager.TAG).get()
                        val latestFiles = CopyDownloadManager.outputRoot(this@DownloadCenterActivity)
                            .listFiles()?.filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in setOf("epub", "cbz", "mp4") }
                            ?.sortedByDescending { it.lastModified() }.orEmpty()
                        latestWorks to latestFiles
                    }
                    works = snapshot.first
                    files = snapshot.second
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    notice = failure.message ?: "无法读取下载队列，将自动重试。"
                } finally {
                    loading = false
                }
            }
        }

        fun runTaskAction(action: suspend () -> Unit) {
            scope.launch {
                try {
                    action()
                    refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    notice = failure.message ?: "下载任务操作失败。"
                }
            }
        }

        LaunchedEffect(Unit) {
            while (isActive) {
                refresh()
                delay(1_200L)
            }
        }

        Scaffold(topBar = {
            TopAppBar(
                title = { Text("下载与离线") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回") } },
                actions = { IconButton(onClick = { scope.launch { refresh() } }) { Icon(Icons.Rounded.Refresh, contentDescription = "刷新") } },
            )
        }) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                notice?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 4.dp)) } }
                item {
                    Text("下载任务", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    if (tasks.isEmpty()) Text(
                        if (loading) "正在读取任务…" else "暂无下载任务。下载请求必须由明确允许离线下载的数据源创建。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(tasks, key = { "task-${it.id}" }) { task ->
                    val work = works.filter { CopyDownloadManager.taskTag(task.id) in it.tags }
                        .maxByOrNull {
                            (when (it.state) {
                                WorkInfo.State.RUNNING -> 4
                                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> 3
                                else -> 1
                            } * 1_000) + it.runAttemptCount
                        }
                    TaskCard(
                        task = task,
                        work = work,
                        onPause = { runTaskAction { CopyDownloadManager.pause(context, task.id) } },
                        onCancel = { runTaskAction { CopyDownloadManager.cancel(context, task.id) } },
                        onResume = { runTaskAction { CopyDownloadManager.resume(context, task.id) } },
                        onRemove = { runTaskAction { CopyDownloadManager.removeTask(context, task.id) } },
                    )
                }
                item {
                    Text("离线文件 · ${files.size}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                    if (files.isEmpty()) Text("下载完成的 EPUB、CBZ、MP4 文件会出现在这里。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(files, key = { it.absolutePath }) { file ->
                    OfflineFileCard(
                        file = file,
                        onOpen = { openFile(file) },
                        onExport = {
                            pendingExport = file
                            exportLauncher.launch(file.name)
                        },
                        onDelete = { fileToDelete = file },
                    )
                }
                item { Text("文件位于应用专属下载目录。卸载应用会移除此目录；需要长期保存时请使用“导出”。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp)) }
            }
        }

        fileToDelete?.let { file ->
            AlertDialog(
                onDismissRequest = { fileToDelete = null },
                title = { Text("删除离线文件？") },
                text = { Text("将从 CopyACGN 的离线目录中删除 ${file.name}。此操作不可撤销。") },
                confirmButton = {
                    TextButton(onClick = {
                        fileToDelete = null
                        scope.launch {
                            try {
                                val removed = withContext(Dispatchers.IO) { file.delete() }
                                if (removed) {
                                    tasks.filter { it.outputPath == file.absolutePath }.forEach { task ->
                                        CopyDownloadManager.updateTask(
                                            context,
                                            task.id,
                                            DownloadStatus.COMPLETED,
                                            outputPath = null,
                                            error = null,
                                        )
                                    }
                                }
                                notice = if (removed) "文件已删除。" else "删除失败，请稍后重试。"
                                refresh()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                notice = failure.message ?: "删除离线文件失败。"
                            }
                        }
                    }) { Text("删除") }
                },
                dismissButton = { TextButton(onClick = { fileToDelete = null }) { Text("取消") } },
            )
        }
    }

    @Composable
    private fun TaskCard(
        task: DownloadTask,
        work: WorkInfo?,
        onPause: () -> Unit,
        onCancel: () -> Unit,
        onResume: () -> Unit,
        onRemove: () -> Unit,
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(task.contentTitle, style = MaterialTheme.typography.titleSmall)
                Text("${task.contentType.name} · ${task.outputFormat.name} · ${task.sourceId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(statusLabel(task.status), style = MaterialTheme.typography.bodySmall)
                Text("执行器：${work?.state?.name ?: "未登记"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (task.status == DownloadStatus.DOWNLOADING) {
                    val hlsProgress = work?.progress?.getInt("hls_progress", -1) ?: -1
                    if (task.outputFormat.name == "MP4" && hlsProgress >= 0) {
                        LinearProgressIndicator(progress = { (hlsProgress / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text("HLS 下载与 MP4 封装：$hlsProgress%", style = MaterialTheme.typography.labelSmall)
                    } else {
                        val completedResources = work?.progress?.getInt("completed_resources", 0) ?: 0
                        val resourceCount = work?.progress?.getInt("resource_count", 0) ?: 0
                        val currentBytes = work?.progress?.getLong("current_resource_bytes", -1L) ?: -1L
                        val currentTotal = work?.progress?.getLong("current_resource_total", -1L) ?: -1L
                        if (currentTotal > 0L) {
                            LinearProgressIndicator(
                                progress = { (currentBytes.toFloat() / currentTotal).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        val resourceStatus = if (resourceCount > 0) "已完成 $completedResources/$resourceCount 个资源 · 当前资源" else "正在准备资源"
                        val currentStatus = if (currentBytes >= 0L && currentTotal > 0L) {
                            "${formatBytes(currentBytes)} / ${formatBytes(currentTotal)}"
                        } else if (currentBytes >= 0L) {
                            "${formatBytes(currentBytes)} · 总大小未知"
                        } else ""
                        Text("$resourceStatus $currentStatus".trim(), style = MaterialTheme.typography.labelSmall)
                    }
                }
                task.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                task.outputPath?.let { Text("已保存：${File(it).name}", style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        task.status in setOf(DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING, DownloadStatus.PACKAGING, DownloadStatus.VERIFYING) -> {
                            TextButton(onClick = onPause) { Text("暂停") }
                            TextButton(onClick = onCancel) { Text("取消") }
                        }
                        task.status in setOf(DownloadStatus.PAUSED, DownloadStatus.FAILED) -> TextButton(onClick = onResume) { Text("继续 / 重试") }
                        else -> Unit
                    }
                    TextButton(onClick = onRemove) { Text("移除记录") }
                }
            }
        }
    }

    @Composable
    private fun OfflineFileCard(file: File, onOpen: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(file.name.substringAfter('_').substringBeforeLast('.'), style = MaterialTheme.typography.titleSmall)
                Text("${file.extension.uppercase(Locale.ROOT)} · ${formatBytes(file.length())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = onOpen) { Text("打开") }
                    TextButton(onClick = onExport) { Text("导出") }
                    TextButton(onClick = onDelete) { Text("删除") }
                }
            }
        }
    }

    private fun openFile(file: File) {
        runCatching {
            val root = CopyDownloadManager.outputRoot(this).canonicalFile
            val safeFile = file.canonicalFile
            require(safeFile.path.startsWith(root.path + File.separator) && safeFile.isFile) {
                "文件不在 CopyACGN 下载目录内。"
            }
            when (safeFile.extension.lowercase(Locale.ROOT)) {
                "cbz", "epub" -> startActivity(Intent(this, OfflineArchiveReaderActivity::class.java).apply {
                    putExtra(OfflineArchiveReaderActivity.EXTRA_FILE_PATH, safeFile.absolutePath)
                })
                "mp4" -> startActivity(Intent(this, com.copyacgn.media.local.LocalVideoLibraryActivity::class.java).apply {
                    putExtra(com.copyacgn.media.local.LocalVideoLibraryActivity.EXTRA_DOWNLOAD_FILE, safeFile.absolutePath)
                })
                else -> error("不支持的离线文件格式。")
            }
        }.onFailure {
            Toast.makeText(this, it.message ?: "无法在 CopyACGN 内打开文件。", Toast.LENGTH_LONG).show()
        }
    }

    private fun statusLabel(status: DownloadStatus): String = when (status) {
        DownloadStatus.QUEUED -> "排队中"
        DownloadStatus.PREPARING -> "准备中"
        DownloadStatus.DOWNLOADING -> "下载中"
        DownloadStatus.PAUSED -> "已暂停"
        DownloadStatus.PACKAGING -> "封装中"
        DownloadStatus.VERIFYING -> "验证中"
        DownloadStatus.COMPLETED -> "已完成"
        DownloadStatus.FAILED -> "失败"
        DownloadStatus.CANCELLED -> "已取消"
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
}
