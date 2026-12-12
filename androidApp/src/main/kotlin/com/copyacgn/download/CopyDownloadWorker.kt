// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.copyacgn.domain.model.DownloadStatus
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

class CopyDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = DOWNLOAD_SEMAPHORE.withPermit { performDownload() }

    private suspend fun performDownload(): Result {
        val id = inputData.getString(INPUT_TASK_ID) ?: return Result.failure()
        val request = CopyDownloadManager.request(applicationContext, id) ?: return Result.failure()
        val packageType = runCatching { DownloadPackage.valueOf(request.getString("packageType")) }
            .getOrElse { return Result.failure() }
        val resources = request.optJSONArray("resources") ?: return Result.failure()
        val outputRoot = CopyDownloadManager.outputRoot(applicationContext)
        val stageRoot = CopyDownloadManager.stageRoot(applicationContext, id)
        val workDir = File(outputRoot, ".$id.partial").apply { mkdirs() }
        var totalDone = 0L
        var lastPersistedProgress = 0L
        var tempOutput: File? = null

        return try {
            setForeground(createForeground(id, "正在准备下载"))
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.PREPARING, clearTotalBytes = true)
            val downloaded = ArrayList<Pair<JSONObject, File>>(resources.length())

            for (index in 0 until resources.length()) {
                ensureActive()
                val resourceCount = resources.length()
                val item = resources.getJSONObject(index)
                val relativeName = safeRelativePath(item.getString("fileName"))
                val target = File(workDir, relativeName).apply { parentFile?.mkdirs() }
                // Reuse a resource atomically completed by an earlier worker attempt. This avoids
                // redownloading the already-finished pages of a large CBZ/EPUB after a later page
                // times out. A .part file is never treated as complete.
                if (target.isFile && target.length() > 0L) {
                    val existingExtension = relativeName.substringAfterLast('.', "").lowercase()
                    if (packageType == DownloadPackage.CBZ ||
                        (packageType == DownloadPackage.EPUB && existingExtension in IMAGE_EXTENSIONS)
                    ) verifyImage(target, existingExtension)
                    if (packageType == DownloadPackage.MP4) verifyMp4(target)
                    totalDone += target.length()
                    downloaded += item to target
                    setProgress(workDataOf(
                        "task_id" to id, "completed_resources" to downloaded.size,
                        "resource_index" to index, "resource_count" to resourceCount,
                        "current_resource_bytes" to target.length(), "current_resource_total" to target.length(),
                        "bytes" to totalDone,
                    ))
                    continue
                }
                val stagedPath = item.optString("stagedPath").takeUnless { it.isBlank() || it == "null" }
                if (stagedPath != null) {
                    val staged = File(stagedPath).canonicalFile
                    require(staged.path.startsWith(stageRoot.canonicalPath + File.separator)) {
                        "Staged resource is outside the task's private directory."
                    }
                    require(staged.isFile) { "Missing staged text resource: $relativeName" }
                    staged.copyTo(target, overwrite = true)
                    totalDone += target.length()
                    downloaded += item to target
                    setProgress(workDataOf(
                        "task_id" to id, "completed_resources" to downloaded.size,
                        "resource_index" to index, "resource_count" to resourceCount,
                        "current_resource_bytes" to target.length(), "current_resource_total" to target.length(),
                        "bytes" to totalDone,
                    ))
                    continue
                }

                val url = item.getString("url")
                require(url.startsWith("https://", ignoreCase = true)) { "Only HTTPS resources are accepted." }
                if (packageType == DownloadPackage.MP4) {
                    val path = url.substringBefore('?').substringBefore('#').lowercase()
                    require(!path.endsWith(".m3u8") && !path.endsWith(".mpd") && !path.endsWith(".m4s")) {
                        "HLS/DASH manifests and media segments are not standalone MP4 files."
                    }
                }
                val partial = File(workDir, "$relativeName.part").apply { parentFile?.mkdirs() }
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.DOWNLOADING, totalDone, clearTotalBytes = true)
                downloadResumable(url, partial, packageType, item.optString("mimeType").takeUnless { it == "null" || it.isBlank() }) { current, total ->
                    setProgress(workDataOf(
                        "task_id" to id,
                        "completed_resources" to downloaded.size,
                        "resource_index" to index,
                        "resource_count" to resourceCount,
                        "current_resource_bytes" to current,
                        "current_resource_total" to (total ?: -1L),
                        "bytes" to (totalDone + current),
                    ))
                    setForeground(createForeground(id, "下载中：${File(relativeName).name}"))
                    if (totalDone + current - lastPersistedProgress >= PROGRESS_PERSIST_INTERVAL_BYTES) {
                        lastPersistedProgress = totalDone + current
                        CopyDownloadManager.updateTask(
                            applicationContext,
                            id,
                            DownloadStatus.DOWNLOADING,
                            progressBytes = totalDone + current,
                            totalBytes = null,
                            clearTotalBytes = true,
                        )
                    }
                }
                val resourceExtension = relativeName.substringAfterLast('.', "").lowercase()
                if (packageType == DownloadPackage.CBZ ||
                    (packageType == DownloadPackage.EPUB && resourceExtension in IMAGE_EXTENSIONS)
                ) {
                    verifyImage(partial, resourceExtension)
                }
                if (target.exists()) require(target.delete()) { "无法替换未完成资源文件：$relativeName" }
                check(partial.renameTo(target)) { "无法完成临时资源文件：$relativeName" }
                totalDone += target.length()
                downloaded += item to target
            }

            ensureActive()
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.PACKAGING, totalDone, clearTotalBytes = true)
            setForeground(createForeground(id, "正在封装文件"))
            val extension = when (packageType) {
                DownloadPackage.EPUB -> "epub"
                DownloadPackage.CBZ -> "cbz"
                DownloadPackage.MP4 -> "mp4"
            }
            val outputName = "${id.take(8)}_${safeFileStem(request.optString("title", "CopyACGN"))}.$extension"
            val output = File(outputRoot, outputName)
            val tempFile = File(outputRoot, ".$id.$extension.tmp")
            tempOutput = tempFile
            tempFile.delete()
            when (packageType) {
                DownloadPackage.EPUB -> packageEpub(request, downloaded, tempFile)
                DownloadPackage.CBZ -> packageCbz(request, downloaded, tempFile)
                DownloadPackage.MP4 -> {
                    val source = downloaded.single().second
                    require(source.length() > 16L) { "MP4 source is empty or incomplete." }
                    verifyMp4(source)
                    // This is a byte-for-byte direct MP4 download, not a remux or transcode.
                    source.copyTo(tempFile, overwrite = true)
                }
            }

            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.VERIFYING, totalDone, clearTotalBytes = true)
            setForeground(createForeground(id, "正在验证文件"))
            verifyPackage(packageType, tempFile)
            ensureActive()
            val backup = File(outputRoot, ".$id.previous")
            backup.delete()
            if (output.exists()) check(output.renameTo(backup)) { "无法备份已有离线文件。" }
            if (!tempFile.renameTo(output)) {
                if (backup.exists()) backup.renameTo(output)
                error("无法保存最终文件。")
            }
            backup.delete()
            tempOutput = null
            workDir.deleteRecursively()
            stageRoot.deleteRecursively()
            setProgress(workDataOf(
                "task_id" to id,
                "completed_resources" to resources.length(),
                "resource_index" to resources.length(),
                "resource_count" to resources.length(),
                "current_resource_bytes" to output.length(),
                "current_resource_total" to output.length(),
                "bytes" to output.length(),
                "total" to output.length(),
            ))
            CopyDownloadManager.updateTask(
                applicationContext,
                id,
                DownloadStatus.COMPLETED,
                progressBytes = output.length(),
                totalBytes = output.length(),
                outputPath = output.absolutePath,
            )
            Result.success(workDataOf("task_id" to id, "output_path" to output.absolutePath, "bytes" to output.length()))
        } catch (cancelled: CancellationException) {
            tempOutput?.delete()
            throw cancelled
        } catch (timeout: SocketTimeoutException) {
            tempOutput?.delete()
            if (isStopped) return Result.failure()
            if (runAttemptCount >= MAX_RETRY_ATTEMPTS) {
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.FAILED, totalDone, error = timeout.message ?: "重试次数已用尽。")
                Result.failure()
            } else {
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.QUEUED, totalDone, error = timeout.message ?: "连接超时，稍后自动重试")
                Result.retry()
            }
        } catch (io: IOException) {
            tempOutput?.delete()
            if (isStopped) return Result.failure()
            if (runAttemptCount >= MAX_RETRY_ATTEMPTS) {
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.FAILED, totalDone, error = io.message ?: "重试次数已用尽。")
                Result.failure()
            } else {
                CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.QUEUED, totalDone, error = io.message ?: "网络暂时不可用，稍后自动重试")
                Result.retry()
            }
        } catch (failure: Exception) {
            tempOutput?.delete()
            if (isStopped) return Result.failure()
            CopyDownloadManager.updateTask(applicationContext, id, DownloadStatus.FAILED, totalDone, error = failure.message ?: "下载失败")
            Result.failure(workDataOf("task_id" to id, "error" to (failure.message ?: "Download failed")))
        }
    }

    private fun ensureActive() {
        if (isStopped) throw CancellationException("Download was stopped by WorkManager.")
    }

    private suspend fun downloadResumable(
        url: String,
        target: File,
        packageType: DownloadPackage,
        expectedMime: String?,
        progress: suspend (Long, Long?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        var offset = target.takeIf { it.isFile }?.length() ?: 0L
        var connection = openConnection(url, offset)
        try {
            var code = connection.responseCode
            require(connection.url.protocol.equals("https", ignoreCase = true)) {
                "A resource redirected away from HTTPS; refusing the connection."
            }
            // Detect retryable server responses before any strict 200/206 assertion, so 408,
            // 429 and 5xx responses enter WorkManager's bounded retry/backoff path.
            if (isRetryableHttpStatus(code)) throw IOException("HTTP $code (temporary server response)")

            val validPartialResponse = offset > 0L && code == HttpURLConnection.HTTP_PARTIAL &&
                connection.getHeaderField("Content-Range").orEmpty().matches(
                    Regex("""(?i)^bytes\s+$offset-\d+/(?:\d+|\*)$""")
                )
            if (offset > 0L && !validPartialResponse) {
                // Range ignored/rejected or malformed. Never append it to the old partial file;
                // restart cleanly unless the response is a retryable failure (handled above).
                target.delete()
                offset = 0L
                connection.disconnect()
                connection = openConnection(url, 0L)
                code = connection.responseCode
                require(connection.url.protocol.equals("https", ignoreCase = true)) {
                    "A resource redirected away from HTTPS; refusing the connection."
                }
                if (isRetryableHttpStatus(code)) throw IOException("HTTP $code (temporary server response)")
                require(code == HttpURLConnection.HTTP_OK) {
                    "Expected a complete resource response after restarting, received HTTP $code."
                }
            } else if (offset == 0L) {
                require(code == HttpURLConnection.HTTP_OK) { "Expected a complete resource response, received HTTP $code." }
            }
            require(code in 200..299) { "HTTP $code while downloading a source-approved resource." }
            val contentType = connection.contentType?.substringBefore(';')?.trim()?.lowercase()
            if (packageType == DownloadPackage.MP4) {
                require(contentType == null || contentType == "video/mp4" || contentType == "application/octet-stream") {
                    "Expected video/mp4, received ${contentType ?: "unknown MIME type"}."
                }
                require(expectedMime == null || expectedMime.equals("video/mp4", true) || expectedMime.equals("application/octet-stream", true))
            } else if (packageType == DownloadPackage.CBZ ||
                (packageType == DownloadPackage.EPUB && expectedMime?.startsWith("image/", true) == true)
            ) {
                require(contentType == null || contentType.startsWith("image/") || contentType == "application/octet-stream") {
                    "Expected an image resource, received ${contentType ?: "unknown MIME type"}."
                }
            }
            if (offset > 0L) require(validPartialResponse) { "Server returned an invalid Content-Range for resume." }
            val contentLength = connection.getHeaderFieldLong("Content-Length", -1L)
            val expectedTotal = if (contentLength >= 0L) contentLength + offset else null
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(target, offset > 0L).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var current = offset
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        output.write(buffer, 0, count)
                        current += count
                        if (expectedTotal != null && current > expectedTotal) {
                            throw IOException("Resource exceeded its declared Content-Length.")
                        }
                        progress(current, expectedTotal)
                    }
                    output.fd.sync()
                    if (expectedTotal != null) require(current == expectedTotal) {
                        "Incomplete resource: expected $expectedTotal bytes, received $current."
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Follow only a small number of HTTPS redirects; never allow a redirect to downgrade to HTTP. */
    private fun isRetryableHttpStatus(code: Int): Boolean = code == 408 || code == 429 || code in 500..599

    private fun openConnection(rawUrl: String, offset: Long): HttpURLConnection {
        var current = URL(rawUrl)
        require(current.protocol.equals("https", true) && current.host.isNotBlank() && current.userInfo == null) {
            "Only absolute HTTPS resource URLs without embedded credentials are accepted."
        }
        repeat(MAX_REDIRECTS + 1) { hop ->
            val connection = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
            }
            val code = connection.responseCode
            if (code !in REDIRECT_CODES) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            require(hop < MAX_REDIRECTS && !location.isNullOrBlank()) {
                "Too many redirects or missing redirect target."
            }
            val next = URL(current, location)
            require(next.protocol.equals("https", true) && next.host.isNotBlank() && next.userInfo == null) {
                "A resource redirect attempted to leave HTTPS or embed credentials."
            }
            current = next
        }
        error("Too many redirects.")
    }

    private fun packageCbz(request: JSONObject, resources: List<Pair<JSONObject, File>>, output: File) {
        require(resources.isNotEmpty()) { "CBZ contains no pages." }
        ZipOutputStream(FileOutputStream(output)).use { zip ->
            resources.forEachIndexed { index, (item, file) ->
                val extension = item.getString("fileName").substringAfterLast('.', "jpg").lowercase()
                require(extension in IMAGE_EXTENSIONS) { "Unsupported comic page format: $extension" }
                require(file.isFile && file.length() > 0L) { "Comic page $index is missing or empty." }
                zip.putNextEntry(ZipEntry("${(index + 1).toString().padStart(4, '0')}.$extension"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            val title = xml(request.optString("title", "Downloaded Comic"))
            val author = xml(request.optString("author", ""))
            val info = """<?xml version="1.0" encoding="utf-8"?><ComicInfo><Title>$title</Title><Writer>$author</Writer><PageCount>${resources.size}</PageCount></ComicInfo>"""
            zip.putNextEntry(ZipEntry("ComicInfo.xml")); zip.write(info.toByteArray(Charsets.UTF_8)); zip.closeEntry()
        }
    }

    private fun packageEpub(request: JSONObject, resources: List<Pair<JSONObject, File>>, output: File) {
        val mapped = resources.map { (item, file) ->
            val path = normalizeEpubPath(item.getString("fileName"))
            require(file.isFile && file.length() > 0L) { "Missing EPUB resource: $path" }
            EpubResource(path, file, item.optBoolean("isCover", false), mediaType(path, item.optString("mimeType")))
        }
        require(mapped.map { it.path }.distinct().size == mapped.size) { "Duplicate EPUB entry path." }
        val reserved = setOf("mimetype", "META-INF/container.xml", "OEBPS/content.opf", "OEBPS/nav.xhtml")
        require(mapped.none { it.path in reserved }) { "EPUB source resources cannot replace reserved package metadata paths." }
        val chapters = mapped.filter { it.mediaType == "application/xhtml+xml" }
        require(chapters.isNotEmpty()) { "EPUB requires at least one XHTML chapter." }
        val cover = mapped.firstOrNull { it.isCover && it.mediaType.startsWith("image/") }
        val cssPath = "OEBPS/Styles/book.css"
        val finalEntries = mapped.toMutableList()
        var generatedCss: File? = null
        if (finalEntries.none { it.path == cssPath }) {
            generatedCss = File(output.parentFile, ".${output.name}.css.tmp")
            generatedCss.writeText("body{font-family:serif;line-height:1.75;margin:5%;}h1,h2{text-align:center;}img{max-width:100%;height:auto;}p{text-indent:2em;}", Charsets.UTF_8)
            finalEntries += EpubResource(cssPath, generatedCss, false, "text/css")
        }

        try {
        ZipOutputStream(FileOutputStream(output)).use { zip ->
            val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                crc = CRC32().apply { update(mimeBytes) }.value
            }
            zip.putNextEntry(mimeEntry); zip.write(mimeBytes); zip.closeEntry()
            writeZipText(zip, "META-INF/container.xml", """<?xml version="1.0" encoding="UTF-8"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            finalEntries.forEach { entry ->
                zip.putNextEntry(ZipEntry(entry.path))
                entry.file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            val manifestItems = finalEntries.mapIndexed { index, entry ->
                val properties = if (entry.isCover && entry.mediaType.startsWith("image/")) " properties=\"cover-image\"" else ""
                "<item id=\"res$index\" href=\"${xml(entry.path.removePrefix("OEBPS/"))}\" media-type=\"${xml(entry.mediaType)}\"$properties/>"
            }.joinToString("")
            val navHref = "nav.xhtml"
            val navItem = "<item id=\"nav\" href=\"$navHref\" properties=\"nav\" media-type=\"application/xhtml+xml\"/>"
            val spine = chapters.mapNotNull { chapter -> finalEntries.indexOfFirst { it.path == chapter.path }.takeIf { it >= 0 } }
                .joinToString("") { index -> "<itemref idref=\"res$index\"/>" }
            val coverMeta = cover?.let { "<meta name=\"cover\" content=\"res${finalEntries.indexOf(it)}\"/>" }.orEmpty()
            val modified = java.time.Instant.now().toString()
            val opf = """<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" xmlns:dcterms="http://purl.org/dc/terms/" version="3.0" unique-identifier="bookid" xml:lang="zh"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="bookid">urn:uuid:${xml(request.optString("taskId"))}</dc:identifier><dc:title>${xml(request.optString("title", "Book"))}</dc:title><dc:creator>${xml(request.optString("author", ""))}</dc:creator><dc:description>${xml(request.optString("description", ""))}</dc:description><dc:language>zh</dc:language><meta property="dcterms:modified">${xml(modified)}</meta>$coverMeta</metadata><manifest>$manifestItems$navItem</manifest><spine>$spine</spine></package>"""
            writeZipText(zip, "OEBPS/content.opf", opf)
            val nav = """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>${xml(request.optString("title", "Book"))}</title></head><body><nav epub:type="toc"><h1>${xml(request.optString("title", "Book"))}</h1><ol>${chapters.joinToString("") { chapter -> "<li><a href=\"${xml(chapter.path.removePrefix("OEBPS/"))}\">${xml(chapter.path.substringAfterLast('/').substringBeforeLast('.'))}</a></li>" }}</ol></nav></body></html>"""
            writeZipText(zip, "OEBPS/nav.xhtml", nav)
        }
        } finally {
            generatedCss?.delete()
        }
    }

    private data class EpubResource(val path: String, val file: File, val isCover: Boolean, val mediaType: String)

    private fun normalizeEpubPath(raw: String): String {
        val safe = safeRelativePath(raw)
        if (safe.startsWith("OEBPS/")) return safe
        val extension = safe.substringAfterLast('.', "").lowercase()
        val folder = when (extension) {
            "xhtml", "html" -> "Text"
            "css" -> "Styles"
            else -> "Images"
        }
        return "OEBPS/$folder/$safe"
    }

    private fun mediaType(path: String, declared: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "xhtml", "html" -> "application/xhtml+xml"
        "css" -> "text/css"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "woff", "woff2" -> if (path.endsWith(".woff2", true)) "font/woff2" else "font/woff"
        else -> declared.takeIf { it.isNotBlank() && it != "null" } ?: "application/octet-stream"
    }

    private fun verifyPackage(type: DownloadPackage, file: File) {
        require(file.isFile && file.length() > 0L) { "Output package is empty." }
        when (type) {
            DownloadPackage.MP4 -> verifyMp4(file)
            DownloadPackage.CBZ -> ZipFile(file).use { zip ->
                require(zip.getEntry("ComicInfo.xml") != null) { "CBZ metadata is missing." }
                require(zip.entries().asSequence().any { it.name.matches(Regex("[0-9]{4,}\\.(jpg|jpeg|png|webp|gif)", RegexOption.IGNORE_CASE)) }) {
                    "CBZ has no numbered comic pages."
                }
            }
            DownloadPackage.EPUB -> ZipFile(file).use { zip ->
                val required = listOf("mimetype", "META-INF/container.xml", "OEBPS/content.opf", "OEBPS/nav.xhtml")
                required.forEach { require(zip.getEntry(it) != null) { "EPUB missing $it" } }
                val first = zip.entries().asSequence().firstOrNull()
                require(first?.name == "mimetype" && first.method == ZipEntry.STORED) {
                    "EPUB mimetype must be the first, uncompressed ZIP entry."
                }
                val mime = zip.getInputStream(zip.getEntry("mimetype")).bufferedReader(Charsets.US_ASCII).use { it.readText() }
                require(mime == "application/epub+zip") { "Invalid EPUB mimetype." }
                require(zip.entries().asSequence().any { it.name.startsWith("OEBPS/Text/") && it.name.endsWith(".xhtml", true) }) {
                    "EPUB contains no chapter XHTML."
                }
            }
        }
    }

    private fun verifyMp4(file: File) {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            require(length >= 16L) { "MP4 file is too small." }
            raf.seek(4L)
            val type = ByteArray(4)
            raf.readFully(type)
            require(String(type, Charsets.US_ASCII) == "ftyp") { "Downloaded file is not a recognizable MP4 container." }

            // Validate top-level ISO-BMFF atom boundaries and require a movie metadata atom.
            // This does not decode media or guarantee codec compatibility; it catches obvious
            // truncated/HTML-error payloads masquerading as MP4 files.
            var position = 0L
            var sawMovieAtom = false
            var atomCount = 0
            while (position + 8L <= length && atomCount < 100_000) {
                raf.seek(position)
                val sizeBytes = ByteArray(4)
                val typeBytes = ByteArray(4)
                raf.readFully(sizeBytes)
                raf.readFully(typeBytes)
                val size32 = ((sizeBytes[0].toLong() and 0xff) shl 24) or
                    ((sizeBytes[1].toLong() and 0xff) shl 16) or
                    ((sizeBytes[2].toLong() and 0xff) shl 8) or
                    (sizeBytes[3].toLong() and 0xff)
                val atomType = String(typeBytes, Charsets.US_ASCII)
                val headerSize: Long
                val atomSize: Long
                if (size32 == 1L) {
                    require(position + 16L <= length) { "Invalid extended MP4 atom header." }
                    val extended = ByteArray(8)
                    raf.readFully(extended)
                    atomSize = extended.fold(0L) { acc, byte -> (acc shl 8) or (byte.toLong() and 0xff) }
                    headerSize = 16L
                } else {
                    atomSize = if (size32 == 0L) length - position else size32
                    headerSize = 8L
                }
                require(atomSize >= headerSize && atomSize <= length - position) { "MP4 contains an invalid or truncated atom." }
                if (atomType == "moov") sawMovieAtom = true
                position += atomSize
                atomCount++
                if (size32 == 0L) break
            }
            require(position == length && atomCount > 0 && sawMovieAtom) {
                "MP4 is incomplete or has no movie metadata atom."
            }
        }
    }

    private fun verifyImage(file: File, extension: String) {
        require(file.isFile && file.length() >= 12L) { "Image page is empty or truncated." }
        val header = ByteArray(12)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                if (count < 0) break
                offset += count
            }
            require(offset == header.size) { "Image page is truncated." }
        }
        val valid = when (extension) {
            "jpg", "jpeg" -> header[0] == 0xff.toByte() && header[1] == 0xd8.toByte()
            "png" -> header.copyOfRange(0, 8).contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))
            "gif" -> String(header.copyOfRange(0, 6), Charsets.US_ASCII) in setOf("GIF87a", "GIF89a")
            "webp" -> String(header.copyOfRange(0, 4), Charsets.US_ASCII) == "RIFF" &&
                String(header.copyOfRange(8, 12), Charsets.US_ASCII) == "WEBP"
            else -> false
        }
        require(valid) { "Downloaded page bytes do not match .$extension image format." }
    }

    private fun safeRelativePath(raw: String): String {
        val normalized = raw.replace('\\', '/')
        require(normalized.isNotBlank() && !normalized.startsWith('/') && !normalized.contains('\u0000'))
        val parts = normalized.split('/')
        require(parts.all { it.isNotBlank() && it != "." && it != ".." && it.length <= 120 })
        require(parts.none { part -> part.any { it.code < 0x20 } })
        return parts.joinToString("/")
    }

    private fun safeFileStem(raw: String): String = raw.trim()
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .take(100)
        .ifBlank { "CopyACGN" }

    private fun xml(raw: String): String = raw.filter { it == '\n' || it == '\r' || it == '\t' || it.code >= 0x20 }
        .replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

    private fun writeZipText(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry()
    }

    private fun createForeground(taskId: String, text: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "copyacgn_downloads"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "CopyACGN 下载", NotificationManager.IMPORTANCE_LOW))
        }
        val notification: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(applicationContext)
        }.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("CopyACGN 下载")
            .setContentText(text)
            .setOngoing(true)
            .build()
        val notificationId = 4107 + (taskId.hashCode() and 0x7fff)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(notificationId, notification)
    }

    companion object {
        const val INPUT_TASK_ID = "task_id"
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val PROGRESS_PERSIST_INTERVAL_BYTES = 1L * 1024L * 1024L
        private const val MAX_RETRY_ATTEMPTS = 5
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif")
        internal val DOWNLOAD_SEMAPHORE = Semaphore(2)
    }
}
