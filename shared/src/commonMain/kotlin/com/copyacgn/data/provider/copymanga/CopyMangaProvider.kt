package com.copyacgn.data.provider.copymanga

import kotlinx.coroutines.CancellationException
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
) : BuiltInBranchProvider, WorkDetailProvider, ContentStructureProvider, FilterOptionsProvider, MangaContentProvider, NovelContentProvider {
    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "云端漫画与轻小说（实验）",
        capabilities = setOf(
            ProviderCapability.CATALOG, ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL, ProviderCapability.CONTENT_STRUCTURE,
            ProviderCapability.FILTER_OPTIONS,
            ProviderCapability.MANGA_PAGES, ProviderCapability.NOVEL_CONTENT,
        ),
        supportedTypes = setOf(ContentType.MANGA, ContentType.LIGHT_NOVEL),
    )
    private val health = NodeHealthTracker(clock)
    private val network = CloudNetwork(client, health, clock)
    private var mirrorSelection: () -> CopyMangaMirrorSelection = { CopyMangaMirrorSelection() }
    private val readingContentProvider = CopyMangaReadingContentProvider(network) { mirrorSelection() }

    /** Bound by BuiltInProvider so the Profile screen controls real network requests. */
    internal fun bindMirrorSelection(selection: () -> CopyMangaMirrorSelection) {
        mirrorSelection = selection
    }

    override suspend fun mangaChapterContent(
        contentId: ContentId,
        chapterId: ChapterId,
    ) = readingContentProvider.mangaChapterContent(contentId, chapterId)

    override suspend fun novelVolumeContent(
        contentId: ContentId,
        volumeId: VolumeId,
    ) = readingContentProvider.novelVolumeContent(contentId, volumeId)

    private val detailCacheMutex = Mutex()
    private val detailCache = mutableMapOf<ContentId, CacheEntry>()
    override suspend fun catalog(request: PageRequest): Page<WorkSummary> = combinedPage(request) { type, offset, limit ->
        val filters = filterParameters(request.filters, type)
        when (type) {
            ContentType.MANGA -> fetchMangaPage("/api/v3/comics", mapOf("free_type" to "1", "ordering" to "-popular") + filters, null, offset, limit)
            ContentType.LIGHT_NOVEL -> fetchNovelPage("/api/v3/books", mapOf("ordering" to "-popular") + filters, offset, limit)
            ContentType.ANIME -> error("Anime is not supported by this provider.")
        }
    }
    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        if (!request.filters.isEmpty()) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "CopyManga 搜索端点未声明动态筛选能力；请在分类目录中筛选。")
        }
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

    override suspend fun filterOptions(contentType: ContentType): ProviderFilterOptions = when (contentType) {
        ContentType.MANGA -> {
            val selection = mirrorSelection()
            try {
                val response = apiGet("/api/v3/h5/filter/comic/tags", mapOf("type" to "1"), selection)
                CopyMangaFilterParser.parseMangaFilterOptions(response, PROVIDER_ID)
            } catch (failure: ProviderException) {
                val canUseFallback = failure.reason == ProviderException.Reason.NOT_FOUND ||
                    (failure.allowEndpointFailover && failure.reason in setOf(ProviderException.Reason.UNAVAILABLE, ProviderException.Reason.INVALID_DATA))
                if (!canUseFallback) throw failure
                // The API family was already tried above. Use MAPI only here so the
                // fallback path cannot retry the exhausted API family a second time.
                val fallback = getMangaFromMapi(
                    "/api/v3/theme/comic/count",
                    mapOf("free_type" to "1", "limit" to "500", "offset" to "0"),
                    selection,
                )
                CopyMangaFilterParser.parseMangaThemeCountOptions(fallback, PROVIDER_ID)
            }
        }
        ContentType.LIGHT_NOVEL -> {
            val response = apiGet(
                "/api/v3/theme/book/count",
                mapOf("free_type" to "1", "limit" to "500", "offset" to "0"),
            )
            CopyMangaFilterParser.parseNovelFilterOptions(response, PROVIDER_ID)
        }
        ContentType.ANIME -> ProviderFilterOptions(PROVIDER_ID, contentType, emptyList())
    }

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
        val selection = mirrorSelection()
        val detailDeferred = async { apiGet("/api/v3/book/${reference.pathWord}", selection = selection) }
        val volumesDeferred = async { apiGet("/api/v3/book/${reference.pathWord}/volumes", selection = selection) }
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
    private suspend fun <T> runWithApiFallback(
        selection: CopyMangaMirrorSelection = mirrorSelection(),
        operation: suspend (CloudChannel) -> T,
    ): T = try {
        operation(CopyMangaEndpoints.mangaChannel(selection))
    } catch (failure: ProviderException) {
        if (!failure.allowEndpointFailover || failure.reason !in setOf(ProviderException.Reason.UNAVAILABLE, ProviderException.Reason.INVALID_DATA)) throw failure
        operation(CopyMangaEndpoints.apiChannel(selection))
    }
    private suspend fun getMangaWithApiFallback(path: String, parameters: Map<String, String>) = runWithApiFallback { channel ->
        network.getJson(channel, path, parameters, CopyMangaJsonParser::unwrapResults)
    }
    private suspend fun getMangaFromMapi(
        path: String,
        parameters: Map<String, String>,
        selection: CopyMangaMirrorSelection,
    ) = network.getJson(
        CopyMangaEndpoints.mangaChannel(selection),
        path,
        parameters,
        CopyMangaJsonParser::unwrapResults,
    )

    private suspend fun apiGet(
        path: String,
        parameters: Map<String, String> = emptyMap(),
        selection: CopyMangaMirrorSelection = mirrorSelection(),
    ) = network.getJson(
        CopyMangaEndpoints.apiChannel(selection),
        path,
        if ("platform" in parameters) parameters else parameters + ("platform" to "3"),
        CopyMangaJsonParser::unwrapResults,
    )

    private fun filterParameters(filter: CatalogFilter, type: ContentType): Map<String, String> {
        if (filter.providerId != null && filter.providerId != PROVIDER_ID) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "筛选项不属于 CopyManga Provider。")
        }
        if (filter.contentType != null && filter.contentType != type) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "筛选项与当前内容类型不匹配。")
        }
        if (filter.selected.keys.any { it !in setOf(FilterDimension.GENRE, FilterDimension.REGION, FilterDimension.STATUS, FilterDimension.SORT) }) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "CopyManga 不支持该筛选维度。")
        }
        fun single(dimension: FilterDimension): String? {
            val values = filter.values(dimension)
            if (values.size > 1) throw ProviderException(ProviderException.Reason.INVALID_DATA, "该筛选维度只允许选择一个值。")
            return values.firstOrNull()
        }
        val genre = single(FilterDimension.GENRE)
        val region = single(FilterDimension.REGION)
        val status = single(FilterDimension.STATUS)
        val sort = single(FilterDimension.SORT)
        if (region != null && status != null) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "地区与状态共用源站筛选参数，请只选择其中一项。")
        }
        val orderingValues = if (type == ContentType.MANGA) setOf("-popular", "-datetime_updated", "popular")
            else setOf("-popular", "-datetime_updated")
        if (sort != null && sort !in orderingValues) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "排序值不属于当前 CopyManga 内容类型。")
        }
        if (type == ContentType.LIGHT_NOVEL && (region != null || status != null)) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "轻小说数据源未声明地区或状态筛选。")
        }
        val top = status ?: region
        if (type == ContentType.MANGA && top != null && top !in setOf("finish", "korea", "west")) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "漫画地区／状态筛选值无效。")
        }
        return buildMap {
            if (!genre.isNullOrBlank()) put("theme", genre)
            if (!top.isNullOrBlank()) put("top", top)
            if (!sort.isNullOrBlank()) put("ordering", sort)
        }
    }

    private suspend fun combinedPage(request: PageRequest, loader: suspend (ContentType, Int, Int) -> CopyPage): Page<WorkSummary> = coroutineScope {
        if (request.type == null && !request.filters.isEmpty()) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "请先选择漫画或轻小说，再应用该 Provider 的题材筛选。")
        }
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
        val mangaDeferred = async { safeBranchLoad { loader(ContentType.MANGA, cursor.mangaOffset, request.limit) } }
        val novelDeferred = async { safeBranchLoad { loader(ContentType.LIGHT_NOVEL, cursor.novelOffset, request.limit) } }
        val mangaResult = mangaDeferred.await()
        val novelResult = novelDeferred.await()
        val manga = mangaResult.getOrNull()
        val novel = novelResult.getOrNull()
        if (manga == null && novel == null) {
            throw ProviderException(ProviderException.Reason.UNAVAILABLE, "漫画与轻小说目录分支均暂不可用。",
                mangaResult.exceptionOrNull() ?: novelResult.exceptionOrNull())
        }
        val items = mutableListOf<WorkSummary>()
        var mangaConsumed = 0
        var novelConsumed = 0
        val mangaItems = manga?.items.orEmpty()
        val novelItems = novel?.items.orEmpty()
        while (items.size < request.limit && (mangaConsumed < mangaItems.size || novelConsumed < novelItems.size)) {
            if (mangaConsumed < mangaItems.size && items.size < request.limit) items += mangaItems[mangaConsumed++]
            if (novelConsumed < novelItems.size && items.size < request.limit) items += novelItems[novelConsumed++]
        }
        // A failed branch keeps its old cursor so the next page can retry it.
        val nextManga = if (manga == null) cursor.mangaOffset else cursor.mangaOffset + mangaConsumed
        val nextNovel = if (novel == null) cursor.novelOffset else cursor.novelOffset + novelConsumed
        val mangaHasMore = manga == null || nextManga < manga.total
        val novelHasMore = novel == null || nextNovel < novel.total
        if (items.isEmpty() && (manga == null || novel == null)) {
            throw ProviderException(ProviderException.Reason.UNAVAILABLE, "一个目录分支失败，另一个分支本页没有可返回的作品。",
                mangaResult.exceptionOrNull() ?: novelResult.exceptionOrNull())
        }
        Page(items.distinctBy { it.id }, if ((mangaHasMore || novelHasMore) && items.isNotEmpty()) "$nextManga:$nextNovel" else null)
    }

    private suspend fun safeBranchLoad(loader: suspend () -> CopyPage): Result<CopyPage> = try {
        Result.success(loader())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        Result.failure(failure)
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
        private fun createDefaultClient() = HttpClient { followRedirects = false; install(HttpTimeout) { requestTimeoutMillis = 10_000; connectTimeoutMillis = 5_000; socketTimeoutMillis = 8_000 } }
    }
}
