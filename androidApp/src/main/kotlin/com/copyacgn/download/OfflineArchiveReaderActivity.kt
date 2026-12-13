// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.util.Xml
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.FileProvider
import com.copyacgn.applyReaderImmersiveSystemUi
import com.copyacgn.ui.reader.LocalReaderImmersiveSystemUi
import androidx.lifecycle.lifecycleScope
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.DownloadStatus
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.MangaPage
import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.repository.ProgressRepository
import com.copyacgn.download.AndroidDownloadTaskStore
import com.copyacgn.data.AndroidUserDataStore
import kotlinx.coroutines.flow.first
import com.copyacgn.domain.repository.ReaderPreferencesRepository
import com.copyacgn.domain.repository.ReadingContentRepository
import com.copyacgn.ui.reader.LocalGlobalTraditionalToSimplified
import com.copyacgn.ui.screens.ReaderScreen
import com.copyacgn.ui.state.ReaderController
import com.copyacgn.ui.theme.CopyAcgnTheme
import com.russhwolf.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Opens downloaded EPUB/CBZ packages inside the existing shared ReaderScreen.
 * Archive extraction is constrained to cacheDir/offline-reader/<fingerprint>.
 */
class OfflineArchiveReaderActivity : ComponentActivity() {
    companion object {
        private const val TAG = "OfflineArchiveReader"
        const val EXTRA_FILE_PATH = "com.copyacgn.extra.OFFLINE_ARCHIVE_PATH"
        private const val MAX_ENTRIES = 5_000
        private const val MAX_ENTRY_BYTES = 32L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 512L * 1024L * 1024L
        private const val MAX_ARCHIVE_BYTES = 512L * 1024L * 1024L
        private const val MAX_CACHE_BYTES = 1024L * 1024L * 1024L
        private const val MAX_CACHE_BOOKS = 5
        private const val CACHE_MAX_AGE_MS = 14L * 24L * 60L * 60L * 1000L
        private val cacheCleanupLock = Any()
        private val appReaderScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")
    }

    private var loadingText by mutableStateOf("正在解析离线文件…")
    private var failure by mutableStateOf<String?>(null)
    private var failureDiagnostic by mutableStateOf("")
    private var controller by mutableStateOf<ReaderController?>(null)
    private var contentType by mutableStateOf(ContentType.MANGA)
    private var sectionId by mutableStateOf("")
    private var workTitle by mutableStateOf("离线作品")
    private lateinit var preferencesRepository: ReaderPreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rawPath = intent.getStringExtra(EXTRA_FILE_PATH)
        preferencesRepository = com.copyacgn.data.repository.SettingsReaderPreferencesRepository(Settings())
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalReaderImmersiveSystemUi provides { immersive ->
                    this@OfflineArchiveReaderActivity.applyReaderImmersiveSystemUi(immersive)
                },
            ) {
            val preferences by preferencesRepository.preferences.collectAsState()
            CopyAcgnTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalGlobalTraditionalToSimplified provides preferences.convertTraditionalToSimplified,
                ) {
                    val activeController = controller
                    when {
                        activeController != null -> {
                            // Observe the actual controller result, not merely the parser result.
                            // The test marker therefore cannot report "ready" while ReaderController
                            // is still loading or has rejected the parsed content.
                            val readerState by activeController.state.collectAsState()
                            val readerStatus = when {
                                readerState.isLoading -> "offline-archive-reader-loading:$workTitle"
                                readerState.errorMessage != null ->
                                    "offline-archive-reader-error:${readerState.errorMessage}"
                                contentType == ContentType.MANGA && readerState.mangaChapter != null ->
                                    "offline-archive-ready:$workTitle;pages=${readerState.mangaChapter!!.pages.size}"
                                contentType == ContentType.LIGHT_NOVEL && readerState.novelVolume != null -> {
                                    val volume = readerState.novelVolume!!
                                    val imageCount = volume.blocks.count { it is NovelContentBlock.Illustration }
                                    val headingOrder = volume.blocks
                                        .filterIsInstance<NovelContentBlock.Heading>()
                                        .joinToString(">") { it.title }
                                    "offline-archive-ready:$workTitle;blocks=${volume.blocks.size},images=$imageCount;headings=$headingOrder"
                                }
                                else -> "offline-archive-reader-error:ReaderController returned no content"
                            }
                            Box(
                                modifier = Modifier.fillMaxSize().semantics {
                                    // Stable accessibility marker for tests; visible reader layout is unchanged.
                                    contentDescription = readerStatus
                                },
                            ) {
                                ReaderScreen(
                                    controller = activeController,
                                    contentType = contentType,
                                    sectionId = sectionId,
                                    workTitle = workTitle,
                                    onBack = ::finish,
                                )
                            }
                        }
                        failure != null -> Box(
                            modifier = Modifier.fillMaxSize().semantics {
                                contentDescription = "offline-archive-error:$failureDiagnostic"
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(failure ?: "离线文件解析失败")
                        }
                        else -> Box(
                            modifier = Modifier.fillMaxSize().semantics {
                                contentDescription = "offline-archive-loading:$loadingText"
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Text(loadingText, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            }
        }
        lifecycleScope.launch {
            try {
                require(!rawPath.isNullOrBlank()) { "缺少离线文件路径。" }
                val root = CopyDownloadManager.outputRoot(this@OfflineArchiveReaderActivity).canonicalFile
                val archive = File(rawPath).canonicalFile
                require(archive.path.startsWith(root.path + File.separator) && archive.isFile) {
                    "文件不在 CopyACGN 专属下载目录内。"
                }
                Log.i(TAG, "Starting ${archive.extension.uppercase(Locale.ROOT)} parse: ${archive.name}")
                val parsed = withContext(Dispatchers.IO) { parseArchive(archive) }
                Log.i(TAG, "Parsed ${archive.name}: type=${parsed.type}, title=${parsed.title}, section=${parsed.sectionId}")
                workTitle = parsed.title
                contentType = parsed.type
                sectionId = parsed.sectionId
                val fingerprint = parsed.fingerprint
                val archivePath = archive.canonicalPath
                val linkedTask = AndroidDownloadTaskStore.repository.observeTasks().first().firstOrNull { task ->
                    task.status == DownloadStatus.COMPLETED && !task.itemId.isNullOrBlank() &&
                        task.outputPath?.let { path -> runCatching { File(path).canonicalPath == archivePath }.getOrDefault(false) } == true
                }
                val contentId = ContentId(linkedTask?.contentId?.takeIf(String::isNotBlank) ?: "offline:$fingerprint")
                val resolvedSectionId = linkedTask?.itemId ?: parsed.sectionId
                sectionId = resolvedSectionId
                val repository = OfflineContentRepository(
                    parsed.manga?.copy(chapterId = ChapterId(resolvedSectionId)),
                    parsed.novel?.copy(volumeId = VolumeId(resolvedSectionId)),
                )
                val progress = AndroidUserDataStore.get(this@OfflineArchiveReaderActivity).progressRepository
                controller = ReaderController(
                    parentScope = appReaderScope,
                    providerId = ProviderId("copyacgn-offline"),
                    contentId = contentId,
                    contentRepository = repository,
                    progressRepository = progress,
                    preferencesRepository = preferencesRepository,
                )
            } catch (cancelled: CancellationException) {
                Log.i(TAG, "Offline archive parsing cancelled: ${rawPath?.let { File(it).name }}")
                throw cancelled
            } catch (error: Exception) {
                val fileName = rawPath?.let { File(it).name } ?: "<missing>"
                Log.e(TAG, "Offline archive parsing failed: $fileName", error)
                val message = error.message?.takeIf(String::isNotBlank) ?: "无法解析离线文件。"
                failureDiagnostic = "${error::class.java.simpleName}: $message"
                failure = message
            }
        }
    }

    override fun onDestroy() {
        controller?.close()
        super.onDestroy()
    }

    private data class ParsedBook(
        val title: String,
        val type: ContentType,
        val sectionId: String,
        val fingerprint: String,
        val manga: MangaChapterContent? = null,
        val novel: NovelVolumeContent? = null,
    )

    private suspend fun parseArchive(file: File): ParsedBook {
        currentCoroutineContext().ensureActive()
        require(file.isFile && file.length() in 1..MAX_ARCHIVE_BYTES) {
            "离线压缩包为空或超过 512 MB 安全限制。"
        }
        val fingerprint = sha256(file)
        val cacheRoot = File(cacheDir, "offline-reader/$fingerprint").canonicalFile
        val allowedCache = File(cacheDir, "offline-reader").canonicalFile
        require(cacheRoot.path.startsWith(allowedCache.path + File.separator) || cacheRoot == allowedCache)
        cacheRoot.mkdirs()
        cacheRoot.setLastModified(System.currentTimeMillis())
        val parsed = when (file.extension.lowercase(Locale.ROOT)) {
            "cbz" -> parseCbz(file, cacheRoot, fingerprint)
            "epub" -> parseEpub(file, cacheRoot, fingerprint)
            else -> error("仅支持 CBZ 和 EPUB。")
        }
        pruneOfflineCache(cacheRoot)
        return parsed
    }

    private suspend fun parseCbz(file: File, cacheRoot: File, fingerprint: String): ParsedBook {
        ZipFile(file).use { zip ->
            val seen = HashSet<String>()
            var total = 0L
            val images = mutableListOf<Pair<String, java.util.zip.ZipEntry>>()
            var title = file.nameWithoutExtension
            var author = ""
            val enumeration = zip.entries()
            var entryCount = 0
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (entry.isDirectory) continue
                currentCoroutineContext().ensureActive()
                entryCount++
                require(entryCount <= MAX_ENTRIES) { "CBZ 文件数量超过安全限制。" }
                val name = validateOfflineArchiveEntryPath(entry.name)
                require(seen.add(name.lowercase(Locale.ROOT))) { "CBZ 中存在重复文件名。" }
                val size = entry.size
                require(size <= MAX_ENTRY_BYTES) { "CBZ 单个文件超过安全限制。" }
                if (size > 0) total += size
                require(total <= MAX_TOTAL_BYTES) { "CBZ 解压总量超过安全限制。" }
                if (name.equals("ComicInfo.xml", true)) {
                    val xml = readUtf8Bounded(zip.getInputStream(entry), 256_000L)
                    val parser = secureParser(xml)
                    var current = ""
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        currentCoroutineContext().ensureActive()
                        if (parser.eventType == XmlPullParser.START_TAG) current = parser.name.lowercase(Locale.ROOT)
                        if (parser.eventType == XmlPullParser.TEXT) {
                            when (current) {
                                "title" -> if (title == file.nameWithoutExtension) title = parser.text.trim().ifBlank { title }
                                "writer", "penciller", "author" -> if (author.isBlank()) author = parser.text.trim()
                            }
                        }
                    }
                } else if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXTENSIONS) {
                    images += name to entry
                }
            }
            require(images.isNotEmpty()) { "CBZ 中没有可阅读的图片。" }
            val sorted = images.sortedWith { left, right -> compareOfflineArchiveNames(left.first, right.first) }
            var extractedBytes = 0L
            val pages = sorted.mapIndexed { index, (name, entry) ->
                val out = File(cacheRoot, "cbz-$index.${name.substringAfterLast('.', "jpg")}").canonicalFile
                require(out.path.startsWith(cacheRoot.path + File.separator))
                val copied = zip.getInputStream(entry).use { input ->
                    FileOutputStream(out).use { output ->
                        copyBounded(input, output, MAX_ENTRY_BYTES, MAX_TOTAL_BYTES - extractedBytes)
                    }
                }
                extractedBytes += copied
                MangaPage("offline-page-$index", index, contentUri(out).toString())
            }
            val displayTitle = if (author.isNotBlank()) "$title — $author" else title
            return ParsedBook(displayTitle, ContentType.MANGA, "offline-chapter", fingerprint,
                manga = MangaChapterContent(ChapterId("offline-chapter"), displayTitle, isLongStrip = false, pages = pages))
        }
    }

    private suspend fun parseEpub(file: File, cacheRoot: File, fingerprint: String): ParsedBook {
        ZipFile(file).use { zip ->
            val byPath = LinkedHashMap<String, java.util.zip.ZipEntry>()
            val seenPaths = HashSet<String>()
            var total = 0L
            var entryCount = 0
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (entry.isDirectory) continue
                currentCoroutineContext().ensureActive()
                entryCount++
                require(entryCount <= MAX_ENTRIES) { "EPUB 文件数量超过安全限制。" }
                val path = validateOfflineArchiveEntryPath(entry.name)
                require(seenPaths.add(path.lowercase(Locale.ROOT))) { "EPUB 中存在重复文件名。" }
                require(entry.size <= MAX_ENTRY_BYTES) { "EPUB 单个文件超过安全限制。" }
                if (entry.size > 0) total += entry.size
                require(total <= MAX_TOTAL_BYTES) { "EPUB 解压总量超过安全限制。" }
                byPath[path] = entry
            }
            val container = byPath["META-INF/container.xml"] ?: error("EPUB 缺少 container.xml。")
            val containerText = readUtf8Bounded(zip.getInputStream(container), 128_000L)
            val rootfile = parseRootfile(containerText)
            val opf = byPath[rootfile] ?: error("EPUB OPF 文件不存在。")
            val opfText = readUtf8Bounded(zip.getInputStream(opf), 2_000_000L)
            val packageInfo = parseOpf(opfText)
            Log.d(TAG, "EPUB package parsed: opf=$rootfile, manifest=${packageInfo.manifest.size}, spine=${packageInfo.spine.size}")
            val opfDir = rootfile.substringBeforeLast('/', "")
            val ordered = packageInfo.spine.mapNotNull { id ->
                val href = packageInfo.manifest[id] ?: return@mapNotNull null
                resolveArchiveReference(opfDir, href)?.let { path -> path to byPath[path] }
            }
            require(ordered.isNotEmpty()) { "EPUB spine 中没有可阅读章节。" }
            val blocks = mutableListOf<NovelContentBlock>()
            var charOffset = 0
            var imageIndex = 0
            val extracted = HashMap<String, File>()
            var extractedBytes = 0L
            for ((chapterPath, entry) in ordered) {
                currentCoroutineContext().ensureActive()
                if (entry == null) continue
                val xhtml = readUtf8Bounded(zip.getInputStream(entry), 4_000_000L)
                val parsedBlocks = parseXhtml(xhtml)
                for (block in parsedBlocks) {
                    when (block) {
                        is ParsedBlock.Heading -> {
                            blocks += NovelContentBlock.Heading("h-${blocks.size}", block.text, blocks.size, charOffset)
                            charOffset += block.text.length
                        }
                        is ParsedBlock.Paragraph -> {
                            if (block.text.isNotBlank()) {
                                blocks += NovelContentBlock.Paragraph("p-${blocks.size}", block.text, charOffset)
                                charOffset += block.text.length + 1
                            }
                        }
                        is ParsedBlock.Image -> {
                            val imagePath = resolveArchiveReference(chapterPath.substringBeforeLast('/', ""), block.src)
                                ?: continue
                            val imageEntry = byPath[imagePath] ?: continue
                            if (!isImagePath(imagePath)) continue
                            val imageFile = extracted[imagePath] ?: File(cacheRoot, "epub-${imageIndex++}.${imagePath.substringAfterLast('.', "jpg")}").canonicalFile.also { target ->
                                require(target.path.startsWith(cacheRoot.path + File.separator))
                                val copied = zip.getInputStream(imageEntry).use { input ->
                                    FileOutputStream(target).use { output ->
                                        copyBounded(input, output, MAX_ENTRY_BYTES, MAX_TOTAL_BYTES - extractedBytes)
                                    }
                                }
                                extractedBytes += copied
                                extracted[imagePath] = target
                            }
                            blocks += NovelContentBlock.Illustration("img-${blocks.size}", contentUri(imageFile).toString(), block.caption, charOffset)
                        }
                    }
                }
            }
            require(blocks.any { it is NovelContentBlock.Paragraph || it is NovelContentBlock.Illustration }) {
                "EPUB spine 未包含可显示的正文或插图。"
            }
            val baseTitle = packageInfo.title.ifBlank { file.nameWithoutExtension }
            val title = if (packageInfo.creator.isNotBlank()) "$baseTitle — ${packageInfo.creator}" else baseTitle
            Log.d(TAG, "EPUB content parsed: orderedItems=${ordered.size}, blocks=${blocks.size}, images=${extracted.size}")
            return ParsedBook(title, ContentType.LIGHT_NOVEL, "offline-volume", fingerprint,
                novel = NovelVolumeContent(VolumeId("offline-volume"), title, blocks = blocks))
        }
    }

    private fun contentUri(file: File): Uri =
        FileProvider.getUriForFile(this, "$packageName.downloadfiles", file)

    private data class OpfData(
        val title: String,
        val creator: String,
        val manifest: Map<String, String>,
        val spine: List<String>,
    )

    private suspend fun parseRootfile(xml: String): String {
        val p = secureParser(xml)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            currentCoroutineContext().ensureActive()
            if (p.eventType == XmlPullParser.START_TAG && p.name.substringAfter(':').equals("rootfile", true)) {
                val raw = p.getAttributeValue(null, "full-path") ?: error("container.xml 缺少 OPF 路径。")
                return validateOfflineArchiveEntryPath(raw)
            }
        }
        error("container.xml 未声明 OPF。")
    }

    private suspend fun parseOpf(xml: String): OpfData {
        val p = secureParser(xml)
        val manifest = linkedMapOf<String, String>()
        val spine = mutableListOf<String>()
        var title = ""
        var creator = ""
        var inTitle = false
        var inCreator = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            currentCoroutineContext().ensureActive()
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name.substringAfter(':').lowercase(Locale.ROOT)) {
                    "title" -> inTitle = true
                    "creator" -> inCreator = true
                    "item" -> {
                        val id = p.getAttributeValue(null, "id")
                        val href = p.getAttributeValue(null, "href")
                        if (!id.isNullOrBlank() && !href.isNullOrBlank()) manifest[id] = href
                    }
                    "itemref" -> p.getAttributeValue(null, "idref")?.let(spine::add)
                }
                XmlPullParser.TEXT -> {
                    if (inTitle && title.isBlank()) title = p.text.trim()
                    if (inCreator && creator.isBlank()) creator = p.text.trim()
                }
                XmlPullParser.END_TAG -> {
                    if (p.name.substringAfter(':').equals("title", true)) inTitle = false
                    if (p.name.substringAfter(':').equals("creator", true)) inCreator = false
                }
            }
        }
        return OpfData(title, creator, manifest, spine)
    }

    private sealed interface ParsedBlock {
        data class Heading(val text: String) : ParsedBlock
        data class Paragraph(val text: String) : ParsedBlock
        data class Image(val src: String, val caption: String) : ParsedBlock
    }

    private suspend fun parseXhtml(xml: String): List<ParsedBlock> {
        val p = secureParser(xml)
        val result = mutableListOf<ParsedBlock>()
        val text = StringBuilder()
        var activeTag = ""
        var pendingImage: Pair<String, String>? = null
        var caption = ""
        var inFigure = false
        fun flush() {
            val value = text.toString().replace(Regex("\\s+"), " ").trim()
            if (value.isNotBlank()) {
                if (activeTag.matches(Regex("h[1-6]"))) result += ParsedBlock.Heading(value)
                else result += ParsedBlock.Paragraph(value)
            }
            text.clear()
        }
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            currentCoroutineContext().ensureActive()
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = p.name.substringAfter(':').lowercase(Locale.ROOT)
                    if (tag.matches(Regex("h[1-6]|p|div|blockquote"))) {
                        if (text.isNotEmpty()) flush()
                        activeTag = tag
                    }
                    if (tag == "figure") inFigure = true
                    if (tag == "img") {
                        val src = p.getAttributeValue(null, "src")
                        val alt = p.getAttributeValue(null, "alt").orEmpty()
                        if (!src.isNullOrBlank()) pendingImage = src to alt
                    }
                    if (tag == "figcaption") caption = ""
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    if (pendingImage != null) caption += p.text
                    else text.append(p.text)
                }
                XmlPullParser.END_TAG -> {
                    val tag = p.name.substringAfter(':').lowercase(Locale.ROOT)
                    if (tag.matches(Regex("h[1-6]|p|div|blockquote"))) flush()
                    if (tag == "figcaption") {
                        pendingImage?.let { result += ParsedBlock.Image(it.first, caption.trim().ifBlank { it.second }) }
                        pendingImage = null
                    } else if (tag == "img" && !inFigure) {
                        pendingImage?.let { result += ParsedBlock.Image(it.first, it.second) }
                        pendingImage = null
                    } else if (tag == "figure") {
                        pendingImage?.let { result += ParsedBlock.Image(it.first, caption.trim().ifBlank { it.second }) }
                        pendingImage = null
                        caption = ""
                        inFigure = false
                    }
                }
            }
        }
        if (text.isNotEmpty()) flush()
        pendingImage?.let { result += ParsedBlock.Image(it.first, caption.trim().ifBlank { it.second }) }
        return result
    }

    private fun secureParser(xml: String): XmlPullParser {
        require(!Regex("""(?is)<!\s*(DOCTYPE|ENTITY)\b""").containsMatchIn(xml)) {
            "XML DTD/ENTITY declarations are forbidden."
        }
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        runCatching { parser.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { parser.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        parser.setInput(xml.reader())
        return parser
    }

    private fun resolveArchiveReference(base: String, raw: String): String? {
        val clean = raw.substringBefore('#').substringBefore('?')
        if (clean.isBlank() || clean.startsWith("//") || clean.contains("://")) return null
        val decoded = Uri.decode(clean)
        val combined = if (decoded.startsWith('/')) decoded.removePrefix("/") else listOf(base, decoded).filter { it.isNotBlank() }.joinToString("/")
        val parts = mutableListOf<String>()
        for (part in combined.replace('\\', '/').split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
                else -> parts += part
            }
        }
        return parts.joinToString("/").takeIf { it.isNotBlank() }
    }

    private suspend fun readUtf8Bounded(input: java.io.InputStream, limit: Long): String {
        input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var copied = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                copied += count
                require(copied <= limit) { "EPUB XML 文档超过解析大小限制。" }
                output.write(buffer, 0, count)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }

    private suspend fun copyBounded(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        entryLimit: Long,
        remainingArchiveLimit: Long,
    ): Long {
        require(remainingArchiveLimit > 0L) { "ZIP 实际解压总量超过安全限制。" }
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            copied += count
            require(copied <= entryLimit && copied <= remainingArchiveLimit) {
                "ZIP entry 或实际解压总量超过安全限制。"
            }
            output.write(buffer, 0, count)
        }
        return copied
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(file.name.toByteArray(Charsets.UTF_8))
        digest.update(file.length().toString().toByteArray(Charsets.UTF_8))
        digest.update(file.extension.lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        FileInputStream(file).use { input ->
            val buffer = ByteArray(128 * 1024)
            var hashedBytes = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                hashedBytes += count
                require(hashedBytes <= MAX_ARCHIVE_BYTES) { "离线压缩包超过 512 MB 安全限制。" }
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun pruneOfflineCache(currentBook: File) {
        synchronized(cacheCleanupLock) {
            val root = File(cacheDir, "offline-reader")
            val now = System.currentTimeMillis()
            val books = root.listFiles()?.filter { it.isDirectory && it.canonicalFile.parentFile == root.canonicalFile }
                ?.sortedByDescending { it.lastModified() }.orEmpty()
            var totalBytes = books.sumOf { directorySize(it) }
            var retained = 0
            for (book in books) {
                if (book.canonicalFile == currentBook.canonicalFile) {
                    retained++
                    continue
                }
                val stale = now - book.lastModified() > CACHE_MAX_AGE_MS
                val overLimit = retained >= MAX_CACHE_BOOKS || totalBytes > MAX_CACHE_BYTES
                if (stale || overLimit) {
                    val size = directorySize(book)
                    book.deleteRecursively()
                    totalBytes = (totalBytes - size).coerceAtLeast(0L)
                } else {
                    retained++
                }
            }
        }
    }

    private fun directorySize(directory: File): Long =
        directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun isImagePath(path: String) = path.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXTENSIONS


}

internal fun compareOfflineArchiveNames(a: String, b: String): Int {
    val left = Regex("\\d+|\\D+").findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
    val right = Regex("\\d+|\\D+").findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
    for (i in 0 until minOf(left.size, right.size)) {
        val x = left[i]
        val y = right[i]
        val comparison = if (x.firstOrNull()?.isDigit() == true && y.firstOrNull()?.isDigit() == true) {
            x.toBigInteger().compareTo(y.toBigInteger())
        } else {
            x.compareTo(y)
        }
        if (comparison != 0) return comparison
    }
    return left.size.compareTo(right.size)
}

private class OfflineContentRepository(
    private val manga: MangaChapterContent?,
    private val novel: NovelVolumeContent?,
) : ReadingContentRepository {
    override suspend fun mangaChapter(
        providerId: ProviderId,
        contentId: ContentId,
        chapterId: ChapterId,
    ): MangaChapterContent = manga?.takeIf { it.chapterId == chapterId }
        ?: error("离线漫画章节不存在。")

    override suspend fun novelVolume(
        providerId: ProviderId,
        contentId: ContentId,
        volumeId: VolumeId,
    ): NovelVolumeContent = novel?.takeIf { it.volumeId == volumeId }
        ?: error("离线轻小说卷不存在。")
}

/** Validates archive paths before they are used for lookup or extraction. */
internal fun validateOfflineArchiveEntryPath(raw: String): String {
    val normalized = raw.replace('\\', '/')
    require(normalized.isNotBlank() && !normalized.startsWith('/') && !normalized.contains(':') && !normalized.contains('\u0000')) {
        "ZIP 中包含绝对或非法路径。"
    }
    val parts = normalized.split('/')
    require(parts.all { it.isNotBlank() && it != "." && it != ".." }) { "ZIP 路径逃逸被拒绝。" }
    return parts.joinToString("/")
}
