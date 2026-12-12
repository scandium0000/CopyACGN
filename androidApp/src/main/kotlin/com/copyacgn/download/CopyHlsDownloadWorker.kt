// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Looper
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.copyacgn.domain.model.DownloadStatus
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

/** Exports a source-approved HTTPS HLS manifest to MP4 with AndroidX Media3 Transformer. */
@OptIn(UnstableApi::class)
class CopyHlsDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = CopyDownloadWorker.DOWNLOAD_SEMAPHORE.withPermit { runTask() }

    private suspend fun runTask(): Result {
        val id = inputData.getString(CopyDownloadWorker.INPUT_TASK_ID) ?: return Result.failure()
        val request = CopyDownloadManager.request(applicationContext, id) ?: run {
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.FAILED, error = "下载请求记录不存在，请重新创建任务。")
            return Result.failure(workDataOf("task_id" to id, "error" to "download request missing"))
        }
        val manifest = request.optString("hlsManifestUrl").takeIf { it.startsWith("https://", true) }
            ?: run {
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.FAILED, error = "HLS 播放清单地址无效，请返回作品详情重新选择下载。")
                return Result.failure(workDataOf("task_id" to id, "error" to "invalid HLS manifest URL"))
            }
        val expiresAt = request.optLong("expiresAtEpochMs", 0L).takeIf { it > 0L }
        if (expiresAt != null && System.currentTimeMillis() >= expiresAt) {
            CopyDownloadManager.updateTask(
                applicationContext,
                id,
                DownloadStatus.FAILED,
                error = "HLS 播放地址已过期，请返回作品详情重新选择下载。",
            )
            return Result.failure(workDataOf("task_id" to id, "error" to "HLS playback URL expired"))
        }
        val headers = try {
            parseHeaders(request)
        } catch (failure: Exception) {
            val message = failure.message?.takeIf(String::isNotBlank) ?: "HLS 请求头无效。"
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.FAILED, error = message)
            return Result.failure(workDataOf("task_id" to id, "error" to message))
        }
        val title = request.optString("title", "CopyACGN 视频")
        val outputRoot = CopyDownloadManager.outputRoot(applicationContext)
        val output = File(outputRoot, "${id.take(8)}_${safeFileStem(title)}.mp4")
        val temporary = File(outputRoot, ".$id.mp4.tmp")

        return try {
            requireValidManifestUrl(manifest)
            setForeground(createForeground(id, "正在准备 HLS 下载"))
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.PREPARING)
            // Transformer exports one adaptive stream. A previous partial MP4 is never treated as complete.
            temporary.delete()
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.DOWNLOADING)
            setForeground(createForeground(id, "正在下载 HLS 分段并封装 MP4"))
            exportHls(manifest, headers, temporary, id)
            ensureActive()
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.PACKAGING)
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.VERIFYING)
            setForeground(createForeground(id, "正在验证 MP4 文件"))
            verifyMp4(temporary)
            val backup = File(outputRoot, ".$id.previous")
            backup.delete()
            if (output.exists()) check(output.renameTo(backup)) { "无法备份已有离线视频。" }
            if (!temporary.renameTo(output)) {
                if (backup.exists()) backup.renameTo(output)
                error("无法保存最终 MP4 文件。")
            }
            backup.delete()
            CopyDownloadManager.updateTask(
                applicationContext,
                id,
                DownloadStatus.COMPLETED,
                progressBytes = output.length(),
                totalBytes = output.length(),
                outputPath = output.absolutePath,
            )
            CopyDownloadManager.stageRoot(applicationContext, id).deleteRecursively()
            Result.success(workDataOf("task_id" to id, "output_path" to output.absolutePath, "bytes" to output.length()))
        } catch (cancelled: CancellationException) {
            temporary.delete()
            throw cancelled
        } catch (failure: Exception) {
            temporary.delete()
            if (isStopped) return Result.failure()
            val message = failure.message?.takeIf(String::isNotBlank) ?: "HLS 视频下载或封装失败。"
            val diagnostic = generateSequence<Throwable>(failure) { it.cause }
                .take(5)
                .joinToString(" | ") { it.message.orEmpty() }
                .lowercase()
            val permanentFailure = listOf(
                "drm", "license", "forbidden", "http 400", "http 401", "http 403",
                "http 404", "http 410", "not found", "parsing_manifest", "parsing_container",
                "decoding_format_unsupported", "encoding_format_unsupported", "muxing_format_unsupported",
                "unsupported", "malformed", "expired",
            ).any { marker -> diagnostic.contains(marker) }
            val transientFailure = listOf(
                "timeout", "timed out", "connection", "http 408", "http 429", "http 500",
                "http 502", "http 503", "http 504", "network",
            ).any { marker -> diagnostic.contains(marker) } || failure is IOException
            if (!permanentFailure && transientFailure && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.QUEUED, error = "$message（将自动重试）")
                Result.retry()
            } else {
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.FAILED, error = message)
                Result.failure(workDataOf("task_id" to id, "error" to message))
            }
        }
    }

    private suspend fun exportHls(
        manifestUrl: String,
        headers: Map<String, String>,
        output: File,
        taskId: String,
    ) {
        val completion = CompletableDeferred<ExportException?>()
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(headers["User-Agent"] ?: USER_AGENT)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(false)
        val mediaSourceFactory = DefaultMediaSourceFactory(applicationContext)
            .setDataSourceFactory(dataSourceFactory)
        val bitmapLoader = DataSourceBitmapLoader.Builder(applicationContext)
            .setDataSourceFactory(dataSourceFactory)
            .build()
        val assetLoaderFactory = DefaultAssetLoaderFactory(
            applicationContext,
            DefaultDecoderFactory(applicationContext),
            Clock.DEFAULT,
            mediaSourceFactory,
            bitmapLoader,
        )
        val transformer = withContext(Dispatchers.Main.immediate) {
            check(Looper.myLooper() == Looper.getMainLooper()) { "Media3 Transformer must be built on its application thread." }
            Transformer.Builder(applicationContext)
                .setAssetLoaderFactory(assetLoaderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        completion.complete(null)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        completion.complete(exportException)
                    }
                })
                .build()
        }
        val item = MediaItem.Builder()
            .setUri(manifestUrl)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        var exportStarted = false
        try {
            withContext(Dispatchers.Main.immediate) {
                transformer.start(item, output.absolutePath)
                exportStarted = true
            }
            setProgress(workDataOf("task_id" to taskId, "hls_progress" to 0))
            val holder = ProgressHolder()
            var lastProgress = 0
            while (!completion.isCompleted) {
                currentCoroutineContext().ensureActive()
                if (isStopped) throw CancellationException("HLS task was stopped by WorkManager.")
                delay(PROGRESS_INTERVAL_MS)
                val state = withContext(Dispatchers.Main.immediate) { transformer.getProgress(holder) }
                if (state == Transformer.PROGRESS_STATE_AVAILABLE && holder.progress != lastProgress) {
                    lastProgress = holder.progress.coerceIn(0, 100)
                    setProgress(workDataOf("task_id" to taskId, "hls_progress" to lastProgress))
                    setForeground(createForeground(taskId, "HLS 下载与 MP4 封装：$lastProgress%"))
                }
            }
            completion.await()?.let { exportError ->
                throw IOException("Media3 HLS export failed (${exportError.errorCodeName}): ${exportError.message}", exportError)
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                if (exportStarted && !completion.isCompleted) {
                    runCatching { transformer.cancel() }
                }
                transformer.removeAllListeners()
            }
        }
    }

    private fun parseHeaders(request: JSONObject): Map<String, String> {
        val json = request.optJSONObject("requestHeaders") ?: JSONObject()
        val output = linkedMapOf<String, String>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val value = json.optString(name)
            require(name.isNotBlank() && name.length <= 128 && name.none { it == '\r' || it == '\n' }) {
                "HLS 请求头名称无效。"
            }
            require(value.length <= 4_096 && value.none { it == '\r' || it == '\n' }) {
                "HLS 请求头内容无效。"
            }
            output[name] = value
        }
        require(output.size <= 32) { "HLS 请求头数量超出限制。" }
        return output
    }

    private fun requireValidManifestUrl(raw: String) {
        val parsed = URL(raw)
        require(parsed.protocol.equals("https", true) && parsed.host.isNotBlank() && parsed.userInfo == null) {
            "只接受无嵌入凭据的 HTTPS HLS 播放清单。"
        }
    }

    private fun verifyMp4(file: File) {
        require(file.isFile && file.length() >= 16L) { "HLS 导出结果为空或不完整。" }
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            raf.seek(4L)
            val ftyp = ByteArray(4)
            raf.readFully(ftyp)
            require(String(ftyp, Charsets.US_ASCII) == "ftyp") { "导出结果不是 MP4 容器。" }
            var position = 0L
            var sawMoov = false
            var sawMdat = false
            var atoms = 0
            while (position + 8L <= length && atoms < 100_000) {
                raf.seek(position)
                val sizeBytes = ByteArray(4)
                val typeBytes = ByteArray(4)
                raf.readFully(sizeBytes)
                raf.readFully(typeBytes)
                val size = sizeBytes.fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xff) }
                val type = String(typeBytes, Charsets.US_ASCII)
                val header = if (size == 1L) 16L else 8L
                val atomSize = when (size) {
                    0L -> length - position
                    1L -> {
                        require(position + 16L <= length) { "MP4 扩展 atom 头损坏。" }
                        val extended = ByteArray(8)
                        raf.readFully(extended)
                        extended.fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xff) }
                    }
                    else -> size
                }
                require(atomSize >= header && atomSize <= length - position) { "MP4 存在截断或越界 atom。" }
                if (type == "moov") sawMoov = true
                if (type == "mdat") sawMdat = true
                position += atomSize
                atoms++
                if (size == 0L) break
            }
            require(position == length && atoms > 0 && sawMoov && sawMdat) {
                "MP4 缺少完整的媒体数据或 moov 元数据。"
            }
        }
    }

    private fun ensureActive() {
        if (isStopped) throw CancellationException("HLS download was stopped by WorkManager.")
    }

    private fun safeFileStem(raw: String): String = raw.trim()
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .take(100)
        .ifBlank { "CopyACGN" }

    private fun createForeground(taskId: String, message: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val channelId = "copyacgn_downloads"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "CopyACGN 下载", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(applicationContext)
        }
        val notification: Notification = builder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("CopyACGN 下载")
            .setContentText(message)
            .setOngoing(true)
            .build()
        val notificationId = 5107 + (taskId.hashCode() and 0x7fff)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(notificationId, notification)
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 4
        private const val PROGRESS_INTERVAL_MS = 500L
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val USER_AGENT = "CopyACGN/1.1 (Android Media3 HLS Export)"
    }
}
