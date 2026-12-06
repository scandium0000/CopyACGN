package com.copyacgn.data.provider.copymanga

import com.copyacgn.data.cloud.CloudChannel
import com.copyacgn.data.cloud.CloudNetwork
import com.copyacgn.data.cloud.NodeHealthTracker
import com.copyacgn.data.provider.BuiltInBranchProvider
import com.copyacgn.domain.model.*
import com.copyacgn.domain.provider.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Public manga/light-novel metadata adapter. No account or credential support. */
@OptIn(ExperimentalTime::class)
class CopyMangaProvider(
    private val client: HttpClient = createDefaultClient(),
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : BuiltInBranchProvider, WorkDetailProvider, ContentStructureProvider {
    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "云端漫画与轻小说（实验）",
        capabilities = setOf(
            ProviderCapability.CATALOG, ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL, ProviderCapability.CONTENT_STRUCTURE,
        ),
        supportedTypes = setOf(ContentType.MANGA, ContentType.LIGHT_NOVEL),
    )
    private val health = NodeHealthTracker(clock)
    private val network = CloudNetwork(client, health, clock)
    private val detailCacheMutex = Mutex()
    private val detailCache = mutableMapOf<ContentId, CacheEntry>()
    override suspend fun catalog(request: PageRequest): Page<WorkSummary> = combinedPage(request) { type, offset, limit ->
        when (type) {
            ContentType.MANGA -> fetchMangaPage("/api/v3/comics", mapOf("free_type" to "1", "ordering" to "-popular"), null, offset, limit)
            ContentType.LIGHT_NOVEL -> fetchNovelPage("/api/v3/books", mapOf("ordering" to "-popular"), offset, limit)
            ContentType.ANIME -> error("Anime is not supported by this provider.")
        }
    }
    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        return combinedPage(request) { type, offset, limit ->
            when (type) {
                ContentType.MANGA -> fetchMangaPage("/api/v3/search/comic", mapOf("q" to keyword, "free_type" to "1", "_update" to "true"), null, offset, limit)
                ContentType.LIGHT_NOVEL -> fetchNovelPage("/api/v3/search/books", mapOf("q" to keyword, "q_type" to ""), offset, limit)
                ContentType.ANIME -> error("Anime is not supported by this provider.")
            }
        }
    }
    override suspend fun workDetail(contentId: ContentId): WorkDetail {
        detailCacheMutex.withLock {
            val cached = detailCache[contentId]
            if (cached != null && cached.expiresAtMs > clock()) return cached.detail
            if (cached != null) detailCache.remove(contentId)
        }
        val detail = loadDetail(contentId)
        detailCacheMutex.withLock {
            if (detailCache.size >= MAX_CACHE_ENTRIES) detailCache.clear()
            detailCache[contentId] = CacheEntry(detail, clock() + DETAIL_TTL_MS)
        }
        return detail
    }
    override suspend fun contentStructure(contentId: ContentId): ContentStructure = workDetail(contentId).structure
    fun close() { client.close() }
    private suspend fun loadDetail(contentId: ContentId): WorkDetail {
        val reference = parseContentId(contentId)
        return when (reference.type) {
            ContentType.MANGA -> loadMangaDetail(reference)
            ContentType.LIGHT_NOVEL -> loadNovelDetail(reference)
            ContentType.ANIME -> throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "该云端适配器不提供动漫。")
        }
    }
    private suspend fun loadMangaDetail(reference: ExternalReference): WorkDetail {
        val results = getMangaWithApiFallback("/api/v3/comic2/${reference.pathWord}", mapOf("platform" to "3"))
        val metadata = CopyMangaJsonParser.parseMangaDetail(results)
        val chapters = fetchMangaChapters(reference.pathWord, metadata.chapterGroup).map {
            Chapter(ChapterId(it.id), it.title, number = it.index + 1)
        }
        return WorkDetail(metadata.summary, metadata.description, metadata.tags, metadata.status, ContentStructure.Manga(chapters = chapters))
    }
    private suspend fun loadNovelDetail(reference: ExternalReference): WorkDetail = coroutineScope {
        val detailDeferred = async { apiGet("/api/v3/book/${reference.pathWord}") }
        val volumesDeferred = async { apiGet("/api/v3/book/${reference.pathWord}/volumes") }
        val metadata = CopyMangaJsonParser.parseNovelDetail(detailDeferred.await())
        val items = CopyMangaJsonParser.parseNovelVolumes(volumesDeferred.await()).sortedBy { it.index }
        val volumes = items.map { Volume(VolumeId(it.id), it.title, number = it.index + 1) }
        val readable = items.map { Chapter(ChapterId("volume-${it.id}"), it.title, volumeId = VolumeId(it.id), number = it.index + 1) }
        WorkDetail(metadata.summary, metadata.description, metadata.tags, metadata.status, ContentStructure.LightNovel(volumes, readable))
    }
    private suspend fun fetchMangaPage(path: String, parameters: Map<String, String>, nestedKey: String?, offset: Int, limit: Int): CopyPage {
        val results = getMangaWithApiFallback(path, parameters + mapOf("limit" to limit.toString(), "offset" to offset.toString()))
        return CopyMangaJsonParser.parsePagedSummaries(results, ContentType.MANGA, nestedKey, offset, limit)
    }
    private suspend fun fetchNovelPage(path: String, parameters: Map<String, String>, offset: Int, limit: Int): CopyPage {
        val results = apiGet(path, parameters + mapOf("limit" to limit.toString(), "offset" to offset.toString()))
        return CopyMangaJsonParser.parsePagedSummaries(results, ContentType.LIGHT_NOVEL, null, offset, limit)
    }
    private suspend fun fetchMangaChapters(pathWord: String, group: String): List<CopyChapterItem> {
        requireSafeSegment(group, "chapter group")
        return runWithApiFallback { channel ->
            val all = mutableListOf<CopyChapterItem>()
            var offset = 0
            var total = Int.MAX_VALUE
            while (offset < total) {
                if (all.size >= MAX_CHAPTERS || offset / CHAPTER_PAGE_SIZE >= MAX_CHAPTER_PAGES) throw ProviderException(ProviderException.Reason.INVALID_DATA, "漫画目录超过当前安全上限。")
                val results = network.getJson(channel, "/api/v3/comic/$pathWord/group/$group/chapters", mapOf(
                    "platform" to "3", "limit" to CHAPTER_PAGE_SIZE.toString(), "offset" to offset.toString(),
                ), CopyMangaJsonParser::unwrapResults)
                val batch = CopyMangaJsonParser.parseMangaChapters(results)
                if (batch.total > MAX_CHAPTERS) throw ProviderException(ProviderException.Reason.INVALID_DATA, "漫画目录超过当前安全上限。")
                all += batch.items; total = batch.total
                if (batch.items.isEmpty()) {
                    if (offset < total) throw ProviderException(ProviderException.Reason.INVALID_DATA, "漫画目录在全部章节返回前出现了异常空页。")
                    break
                }
                offset += batch.items.size
            }
            all.distinctBy { it.id }.sortedBy { it.index }
        }
    }
    private suspend fun <T> runWithApiFallback(operation: suspend (CloudChannel) -> T): T = try {
        operation(CopyMangaEndpoints.mangaChannel)
    } catch (failure: ProviderException) {
        if (!failure.allowEndpointFailover || failure.reason !in setOf(ProviderException.Reason.UNAVAILABLE, ProviderException.Reason.INVALID_DATA)) throw failure
        operation(CopyMangaEndpoints.apiChannel)
    }
    private suspend fun getMangaWithApiFallback(path: String, parameters: Map<String, String>) = runWithApiFallback { channel ->
        network.getJson(channel, path, parameters, CopyMangaJsonParser::unwrapResults)
    }
    private suspend fun apiGet(path: String, parameters: Map<String, String> = emptyMap()) = network.getJson(
        CopyMangaEndpoints.apiChannel, path, if ("platform" in parameters) parameters else parameters + ("platform" to "3"), CopyMangaJsonParser::unwrapResults,
    )
    private suspend fun combinedPage(request: PageRequest, loader: suspend (ContentType, Int, Int) -> CopyPage): Page<WorkSummary> = coroutineScope {
        val cursor = parseCompositeCursor(request.cursor)
        if (request.type == ContentType.ANIME) return@coroutineScope Page(emptyList())
        if (request.type != null) {
            val offset = if (request.type == ContentType.MANGA) cursor.mangaOffset else cursor.novelOffset
            val result = loader(request.type, offset, request.limit)
            val items = result.items.take(request.limit).distinctBy { it.id }
            val nextOffset = offset + items.size
            val nextCursor = if (nextOffset < result.total && items.isNotEmpty()) {
                if (request.type == ContentType.MANGA) "$nextOffset:${cursor.novelOffset}" else "${cursor.mangaOffset}:$nextOffset"
            } else null
            return@coroutineScope Page(items, nextCursor)
        }
        val mangaDeferred = async { loader(ContentType.MANGA, cursor.mangaOffset, request.limit) }
        val novelDeferred = async { loader(ContentType.LIGHT_NOVEL, cursor.novelOffset, request.limit) }
        val manga = mangaDeferred.await(); val novel = novelDeferred.await()
        val items = mutableListOf<WorkSummary>(); var mangaConsumed = 0; var novelConsumed = 0
        while (items.size < request.limit && (mangaConsumed < manga.items.size || novelConsumed < novel.items.size)) {
            if (mangaConsumed < manga.items.size && items.size < request.limit) items += manga.items[mangaConsumed++]
            if (novelConsumed < novel.items.size && items.size < request.limit) items += novel.items[novelConsumed++]
        }
        val nextManga = cursor.mangaOffset + mangaConsumed; val nextNovel = cursor.novelOffset + novelConsumed
        Page(items.distinctBy { it.id }, if ((nextManga < manga.total || nextNovel < novel.total) && items.isNotEmpty()) "$nextManga:$nextNovel" else null)
    }
    private fun parseCompositeCursor(raw: String?): CompositeCursor {
        if (raw == null) return CompositeCursor()
        val parts = raw.split(':'); val manga = parts.getOrNull(0)?.toIntOrNull(); val novel = parts.getOrNull(1)?.toIntOrNull()
        if (parts.size != 2 || manga == null || novel == null || manga < 0 || novel < 0) throw ProviderException(ProviderException.Reason.INVALID_DATA, "云端分页游标无效。")
        return CompositeCursor(manga, novel)
    }
    private fun parseContentId(contentId: ContentId): ExternalReference {
        val parts = contentId.value.split(':', limit = 3)
        if (parts.size != 3 || parts[0] != PROVIDER_ID.value) throw ProviderException(ProviderException.Reason.NOT_FOUND, "作品不属于当前云端 Provider。")
        val type = when (parts[1]) { "manga" -> ContentType.MANGA; "novel" -> ContentType.LIGHT_NOVEL; else -> throw ProviderException(ProviderException.Reason.NOT_FOUND, "云端作品类型无效。") }
        requireSafeSegment(parts[2], "work ID"); return ExternalReference(type, parts[2])
    }
    private fun requireSafeSegment(value: String, label: String) {
        if (value.isBlank() || value.length > 128 || value.any { !it.isLetterOrDigit() && it != '-' && it != '_' }) throw ProviderException(ProviderException.Reason.INVALID_DATA, "$label 包含无效字符。")
    }
    private data class CompositeCursor(val mangaOffset: Int = 0, val novelOffset: Int = 0)
    private data class ExternalReference(val type: ContentType, val pathWord: String)
    private data class CacheEntry(val detail: WorkDetail, val expiresAtMs: Long)
    companion object {
        val PROVIDER_ID = ProviderId("copymanga")
        private const val DETAIL_TTL_MS = 5 * 60 * 1000L
        private const val MAX_CACHE_ENTRIES = 64
        private const val CHAPTER_PAGE_SIZE = 100
        private const val MAX_CHAPTER_PAGES = 50
        private const val MAX_CHAPTERS = 5_000
        private fun createDefaultClient() = HttpClient { install(HttpTimeout) { requestTimeoutMillis = 10_000; connectTimeoutMillis = 5_000; socketTimeoutMillis = 8_000 } }
    }
}
