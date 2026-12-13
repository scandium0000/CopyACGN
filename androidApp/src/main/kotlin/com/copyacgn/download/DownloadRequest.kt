// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.DownloadFormat
import com.copyacgn.domain.model.DownloadStatus
import com.copyacgn.domain.model.DownloadTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.net.URL
import java.util.concurrent.TimeUnit

/** A single source-approved file or UTF-8 document to include in a package. */
data class DownloadResource(
    val fileName: String,
    val url: String? = null,
    val mimeType: String? = null,
    val textContent: String? = null,
    val isCover: Boolean = false,
)

enum class DownloadPackage { EPUB, CBZ, MP4 }

/**
 * A source adapter must set [downloadPermissionConfirmed] only after positively verifying that
 * the source permits the requested offline copy. Playable/readable URLs alone are not permission.
 */
data class DownloadRequest(
    val title: String,
    val packageType: DownloadPackage,
    val resources: List<DownloadResource>,
    val contentId: String,
    val sourceId: String,
    val contentType: DownloadContentType,
    val author: String = "",
    val description: String = "",
    val taskId: String = UUID.randomUUID().toString(),
    val downloadPermissionConfirmed: Boolean = false,
    val hlsManifestUrl: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val expiresAtEpochMs: Long? = null,
    val itemId: String? = null,
    val groupId: String? = null,
    val itemTitle: String? = null,
)

object CopyDownloadManager {
    private const val PREFS = "copyacgn_download_requests_v2"
    private const val KEY_PREFIX = "request_"
    const val TAG = "copyacgn_download_v2"
    private val enqueueMutex = Mutex()

    /**
     * Enqueues durable work. A process-wide worker semaphore caps actual transfers at two while
     * WorkManager retains each task as an independent unique unit (so pausing one cannot cancel
     * other queued tasks).
     */
    suspend fun enqueue(context: Context, request: DownloadRequest): String = withContext(Dispatchers.IO) {
        enqueueMutex.withLock {
        validate(request)
        val safeTaskId = safeTaskId(request.taskId)
        val repository = AndroidDownloadTaskStore.repository
        val existingTasks = repository.observeTasks().first()
        require(existingTasks.none { it.id == safeTaskId }) { "下载任务 ID 已存在。" }
        if (!request.itemId.isNullOrBlank()) {
            val duplicate = existingTasks.firstOrNull { task ->
                task.contentId == request.contentId &&
                    ((task.itemId != null && task.itemId == request.itemId && task.groupId.orEmpty() == request.groupId.orEmpty()) ||
                        (task.itemId == null && !request.itemTitle.isNullOrBlank() && task.contentTitle.endsWith(" - ${request.itemTitle}"))) &&
                    ((task.status == DownloadStatus.COMPLETED && task.outputPath?.let { File(it).isFile } == true) ||
                        task.status in setOf(DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING,
                            DownloadStatus.PAUSED, DownloadStatus.PACKAGING, DownloadStatus.VERIFYING))
            }
            require(duplicate == null) {
                if (duplicate?.status == DownloadStatus.COMPLETED) "该章节/集数已经下载，无需重复下载。"
                else "该章节/集数已经在下载队列中。"
            }
        }
        val stageRoot = stagingRoot(context, safeTaskId).apply { mkdirs() }
        val resourcesJson = JSONArray()
        request.resources.forEachIndexed { index, resource ->
            val entry = JSONObject().apply {
                put("fileName", safeRelativePath(resource.fileName))
                put("mimeType", resource.mimeType ?: JSONObject.NULL)
                put("isCover", resource.isCover)
            }
            if (resource.textContent != null) {
                val staged = File(stageRoot, "text-$index.xhtml")
                staged.writeText(resource.textContent, Charsets.UTF_8)
                entry.put("stagedPath", staged.absolutePath)
            } else {
                entry.put("url", resource.url)
            }
            resourcesJson.put(entry)
        }
        val json = JSONObject().apply {
            put("taskId", safeTaskId)
            put("title", request.title.take(300))
            put("packageType", request.packageType.name)
            put("contentType", request.contentType.name)
            put("contentId", request.contentId.take(512))
            put("sourceId", request.sourceId.take(128))
            put("itemId", request.itemId ?: JSONObject.NULL)
            put("groupId", request.groupId ?: JSONObject.NULL)
            put("itemTitle", request.itemTitle?.take(300) ?: JSONObject.NULL)
            put("author", request.author.take(300))
            put("description", request.description.take(4_000))
            put("hlsManifestUrl", request.hlsManifestUrl ?: JSONObject.NULL)
            put("expiresAtEpochMs", request.expiresAtEpochMs ?: JSONObject.NULL)
            put("requestHeaders", JSONObject(request.requestHeaders))
            put("resources", resourcesJson)
        }
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_PREFIX + safeTaskId, json.toString()).commit(),
        ) { "无法保存下载任务请求。" }

        val workerClass = if (request.hlsManifestUrl != null) CopyHlsDownloadWorker::class.java else CopyDownloadWorker::class.java
        val work = androidx.work.OneTimeWorkRequest.Builder(workerClass)
            .setInputData(workDataOf(CopyDownloadWorker.INPUT_TASK_ID to safeTaskId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(TAG)
            .addTag(taskTag(safeTaskId))
            .build()
        val uniqueName = uniqueWorkName(safeTaskId)
        // Persist the D1 task record before scheduling WorkManager. This ordering prevents a fast
        // worker from writing DOWNLOADING and then being overwritten by a late QUEUED insert.
        val now = System.currentTimeMillis().coerceAtLeast(0L)
        repository.upsert(
            DownloadTask(
                id = safeTaskId,
                contentId = request.contentId,
                contentTitle = request.title.take(300),
                contentType = request.contentType,
                sourceId = request.sourceId,
                outputFormat = when (request.packageType) {
                    DownloadPackage.EPUB -> DownloadFormat.EPUB
                    DownloadPackage.CBZ -> DownloadFormat.CBZ
                    DownloadPackage.MP4 -> DownloadFormat.MP4
                },
                status = DownloadStatus.QUEUED,
                itemId = request.itemId,
                groupId = request.groupId,
                itemTitle = request.itemTitle?.take(300),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        try {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, work)
                .result.get()
        } catch (failure: Exception) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PREFIX + safeTaskId).commit()
            stagingRoot(context, safeTaskId).deleteRecursively()
            repository.remove(safeTaskId)
            throw failure
        }
        safeTaskId
        }
    }

    suspend fun resume(context: Context, taskId: String): Unit = withContext(Dispatchers.IO) {
        val id = safeTaskId(taskId)
        if (request(context, id) == null) return@withContext
        val requestJson = request(context, id) ?: return@withContext
        val workerClass = if (requestJson.optString("hlsManifestUrl").startsWith("https://", true)) CopyHlsDownloadWorker::class.java else CopyDownloadWorker::class.java
        val work = androidx.work.OneTimeWorkRequest.Builder(workerClass)
            .setInputData(workDataOf(CopyDownloadWorker.INPUT_TASK_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(TAG)
            .addTag(taskTag(id))
            .build()
        val repository = AndroidDownloadTaskStore.repository
        val current = repository.observeTasks().first().firstOrNull { it.id == id }
        if (current != null) repository.upsert(current.copy(
            status = DownloadStatus.QUEUED,
            errorMessage = null,
            outputPath = null,
            updatedAtEpochMs = maxOf(System.currentTimeMillis(), current.updatedAtEpochMs),
        ))
        try {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(uniqueWorkName(id), ExistingWorkPolicy.REPLACE, work)
                .result.get()
        } catch (failure: Exception) {
            val latest = repository.observeTasks().first().firstOrNull { it.id == id }
            if (latest != null) repository.upsert(latest.copy(
                status = DownloadStatus.FAILED,
                errorMessage = failure.message ?: "无法重新加入下载队列。",
                updatedAtEpochMs = maxOf(System.currentTimeMillis(), latest.updatedAtEpochMs),
            ))
            throw failure
        }
        Unit
    }

    suspend fun pause(context: Context, taskId: String): Unit = withContext(Dispatchers.IO) {
        val id = safeTaskId(taskId)
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(uniqueWorkName(id)).result.get()
        awaitWorkerStopped(manager, uniqueWorkName(id))
        updateTaskStatus(id, DownloadStatus.PAUSED, context)
        Unit
    }

    suspend fun cancel(context: Context, taskId: String): Unit = withContext(Dispatchers.IO) {
        val id = safeTaskId(taskId)
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(uniqueWorkName(id)).result.get()
        awaitWorkerStopped(manager, uniqueWorkName(id))
        updateTaskStatus(id, DownloadStatus.CANCELLED, context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PREFIX + id).commit()
        cleanupTemporaryFiles(context, id)
        Unit
    }

    /** Removes a task and its unfinished files; completed offline packages are left untouched. */
    suspend fun removeTask(context: Context, taskId: String): Unit = withContext(Dispatchers.IO) {
        val id = safeTaskId(taskId)
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(uniqueWorkName(id)).result.get()
        awaitWorkerStopped(manager, uniqueWorkName(id))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PREFIX + id).commit()
        cleanupTemporaryFiles(context, id)
        AndroidDownloadTaskStore.repository.remove(id)
        Unit
    }

    private fun awaitWorkerStopped(manager: WorkManager, uniqueName: String) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            val infos = manager.getWorkInfosForUniqueWork(uniqueName).get()
            if (infos.none { it.state == androidx.work.WorkInfo.State.RUNNING }) return
            Thread.sleep(100L)
        }
        check(manager.getWorkInfosForUniqueWork(uniqueName).get().none {
            it.state == androidx.work.WorkInfo.State.RUNNING
        }) { "下载任务仍在停止过程中；为避免破坏正在写入的文件，本次没有清理临时数据。" }
    }

    private fun cleanupTemporaryFiles(context: Context, id: String) {
        stagingRoot(context, id).deleteRecursively()
        File(outputRoot(context), ".$id.partial").deleteRecursively()
        File(outputRoot(context), ".$id.epub.tmp").delete()
        File(outputRoot(context), ".$id.cbz.tmp").delete()
        File(outputRoot(context), ".$id.mp4.tmp").delete()
        File(outputRoot(context), ".$id.previous").delete()
    }

    internal fun request(context: Context, id: String): JSONObject? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PREFIX + safeTaskId(id), null)?.let(::JSONObject)

    internal fun stageRoot(context: Context, id: String): File = stagingRoot(context, safeTaskId(id))
    internal fun outputRoot(context: Context): File = File(
        context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "downloads"),
        "CopyACGN",
    ).apply { mkdirs() }
    internal fun taskTag(id: String) = "copyacgn_task_${safeTaskId(id)}"
    private fun uniqueWorkName(id: String) = "copyacgn_download_${safeTaskId(id)}"

    internal suspend fun updateTask(
        context: Context,
        id: String,
        status: DownloadStatus,
        progressBytes: Long? = null,
        totalBytes: Long? = null,
        outputPath: String? = null,
        error: String? = null,
        clearTotalBytes: Boolean = false,
    ) {
        val repository = AndroidDownloadTaskStore.repository
        val current = repository.observeTasks().first().firstOrNull { it.id == id } ?: request(context, id)?.let { json ->
            val now = System.currentTimeMillis().coerceAtLeast(0L)
            DownloadTask(
                id = id,
                contentId = json.optString("contentId", id),
                contentTitle = json.optString("title", "下载任务"),
                contentType = runCatching { DownloadContentType.valueOf(json.optString("contentType")) }.getOrDefault(DownloadContentType.MANGA),
                sourceId = json.optString("sourceId", "unknown"),
                itemId = json.optString("itemId").takeIf { it.isNotBlank() && it != "null" },
                groupId = json.optString("groupId").takeIf { it.isNotBlank() && it != "null" },
                itemTitle = json.optString("itemTitle").takeIf { it.isNotBlank() && it != "null" },
                outputFormat = when (runCatching { DownloadPackage.valueOf(json.optString("packageType")) }.getOrDefault(DownloadPackage.CBZ)) {
                    DownloadPackage.EPUB -> DownloadFormat.EPUB
                    DownloadPackage.CBZ -> DownloadFormat.CBZ
                    DownloadPackage.MP4 -> DownloadFormat.MP4
                },
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
        } ?: return
        val now = maxOf(System.currentTimeMillis().coerceAtLeast(0L), current.updatedAtEpochMs)
        repository.upsert(current.copy(
            status = status,
            progressBytes = progressBytes ?: current.progressBytes,
            totalBytes = if (clearTotalBytes) totalBytes else (totalBytes ?: current.totalBytes),
            outputPath = if (status == DownloadStatus.COMPLETED) outputPath else null,
            errorMessage = error,
            updatedAtEpochMs = now,
        ))
    }

    private suspend fun updateTaskStatus(id: String, status: DownloadStatus, context: Context) {
        updateTask(context, id, status)
    }

    private fun validate(request: DownloadRequest) {
        require(request.downloadPermissionConfirmed) {
            "数据源尚未明确允许离线下载；不能把可阅读/可播放资源自动当作下载授权。"
        }
        require(request.title.isNotBlank() && request.contentId.isNotBlank() && request.sourceId.isNotBlank())
        require(request.itemId == null || (request.itemId.isNotBlank() && request.itemId.length <= 512))
        require(request.groupId == null || (request.groupId.isNotBlank() && request.groupId.length <= 512))
        require(request.itemTitle == null || (request.itemTitle.isNotBlank() && request.itemTitle.length <= 300))
        require(request.taskId.matches(Regex("^[A-Za-z0-9_-]{8,64}$")))
        require(request.resources.size <= MAX_RESOURCES)
        require(request.requestHeaders.size <= 32)
        request.requestHeaders.forEach { (name, value) ->
            require(name.isNotBlank() && name.length <= 128 && name.none { it == '\r' || it == '\n' })
            require(value.length <= 4_096 && value.none { it == '\r' || it == '\n' })
        }
        val expected = when (request.packageType) {
            DownloadPackage.EPUB -> DownloadContentType.LIGHT_NOVEL
            DownloadPackage.CBZ -> DownloadContentType.MANGA
            DownloadPackage.MP4 -> DownloadContentType.ANIME
        }
        require(request.contentType == expected) { "Package type and content type do not match." }
        if (request.hlsManifestUrl != null) {
            require(request.packageType == DownloadPackage.MP4 && request.contentType == DownloadContentType.ANIME)
            require(request.resources.isEmpty()) { "HLS plans must not mix a raw resource list with a manifest." }
            requireSafeHttpsUrl(request.hlsManifestUrl)
            require(request.expiresAtEpochMs == null || request.expiresAtEpochMs > 0L)
            return
        }
        require(request.resources.isNotEmpty())
        val names = request.resources.map { safeRelativePath(it.fileName) }
        require(names.distinct().size == names.size) { "Duplicate package resource path." }
        request.resources.forEach { resource ->
            require((resource.textContent != null) xor (!resource.url.isNullOrBlank())) {
                "Each package resource must contain exactly one staged text body or remote URL."
            }
            resource.url?.let(::requireSafeHttpsUrl)
        }
        when (request.packageType) {
            DownloadPackage.EPUB -> {
                require(request.resources.any { it.textContent != null }) { "EPUB needs XHTML chapter content." }
                require(request.resources.all { it.textContent != null || it.url?.startsWith("https://", true) == true })
                require(request.resources.any { it.fileName.endsWith(".xhtml", true) && it.textContent != null })
            }
            DownloadPackage.CBZ -> {
                require(request.resources.all { it.textContent == null && it.url?.startsWith("https://", true) == true })
                require(request.resources.all { it.fileName.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS })
            }
            DownloadPackage.MP4 -> {
                require(request.resources.size == 1)
                val resource = request.resources.single()
                require(resource.textContent == null && resource.url?.startsWith("https://", true) == true)
                val mediaUrl = resource.url ?: throw IllegalArgumentException("MP4 URL is missing.")
                val parsed = URL(mediaUrl)
                val suffix = parsed.path.trimEnd('/').substringAfterLast('.', "").lowercase()
                require(suffix !in setOf("m3u8", "mpd", "m4s", "ts")) {
                    "HLS/DASH manifests and media segments must use the HLS export worker, not the direct-MP4 path."
                }
                require(suffix == "mp4" || resource.mimeType.equals("video/mp4", true)) {
                    "Direct MP4 packaging accepts only an MP4 file URL."
                }
            }
        }
    }

    private fun requireSafeHttpsUrl(raw: String) {
        require(raw.length in 9..8_192 && raw.none { it.isWhitespace() || it.code < 0x20 }) {
            "Resource URL contains invalid characters."
        }
        val parsed = URL(raw)
        require(parsed.protocol.equals("https", true) && parsed.host.isNotBlank() && parsed.userInfo == null) {
            "Only absolute HTTPS URLs without embedded credentials are accepted."
        }
    }

    private fun safeTaskId(raw: String): String {
        require(raw.matches(Regex("^[A-Za-z0-9_-]{8,64}$"))) { "Invalid task ID." }
        return raw
    }

    private fun safeRelativePath(raw: String): String {
        val normalized = raw.replace('\\', '/')
        require(normalized.isNotBlank() && !normalized.startsWith('/') && !normalized.contains('\u0000'))
        val parts = normalized.split('/')
        require(parts.all { it.isNotBlank() && it != "." && it != ".." && it.length <= 120 })
        require(parts.none { it.any { ch -> ch.code < 0x20 } })
        return parts.joinToString("/")
    }

    private fun stagingRoot(context: Context, id: String) = File(File(context.filesDir, "downloads/.staging"), safeTaskId(id))

    private const val MAX_RESOURCES = 1_000
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif")
}
