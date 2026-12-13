package com.copyacgn.data.provider

import com.copyacgn.data.provider.anime.AnimeSourceCatalog
import com.copyacgn.data.provider.anime.AnimeSourceOption
import com.copyacgn.data.provider.anime.AnimeSourceSettingsStore
import com.copyacgn.data.provider.anime.AnimeLocalSearch
import com.copyacgn.data.provider.age.AgeProvider
import com.copyacgn.data.provider.bangumi.BangumiProvider
import com.copyacgn.data.provider.copymanga.CopyMangaMirrorSettingsStore
import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.data.provider.omofun.OmoFunProvider
import com.copyacgn.data.provider.yinghua.YinghuaProvider
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.MangaContentProvider
import com.copyacgn.domain.provider.NovelContentProvider
import com.copyacgn.domain.provider.FilterOptionsProvider
import com.copyacgn.domain.provider.ProviderFilterOptions
import com.copyacgn.domain.provider.ContentStructureProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.PlaybackProvider
import com.copyacgn.domain.provider.SearchProvider
import com.copyacgn.domain.provider.WorkDetailProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

interface BuiltInBranchProvider : CatalogProvider, SearchProvider

/** Common contract for independently selectable anime metadata adapters. */
interface BuiltInAnimeProvider : BuiltInBranchProvider, WorkDetailProvider, ContentStructureProvider {
    // Built-in anime adapters guarantee resolved detail/structure records once their IDs validate.
    override suspend fun workDetail(contentId: ContentId): WorkDetail
    override suspend fun contentStructure(contentId: ContentId): ContentStructure
    fun close() {}
}

/**
 * The built-in aggregate keeps manga/novel mirrors separate from anime metadata providers.
 * Anime providers are selected as independent adapters; they are not treated as URL mirrors.
 */
class BuiltInProvider(
    private val copyProvider: CopyMangaProvider = CopyMangaProvider(),
    private val animeProvider: BuiltInAnimeProvider = YinghuaProvider(),
    private val bangumiProvider: BangumiProvider? = null,
    private val additionalAnimeProviders: Map<String, BuiltInAnimeProvider> = defaultAnimeProviders(),
) : CatalogProvider, SearchProvider, WorkDetailProvider, ContentStructureProvider, FilterOptionsProvider, MangaContentProvider, NovelContentProvider, PlaybackProvider {
    /** Shared by the manga and light-novel branches; MAPI and API selections remain independent. */
    val mirrorSettings = CopyMangaMirrorSettingsStore()

    private val bangumiBranchProvider = bangumiProvider?.let(::BangumiBranchAdapter)

    /** All independently registered anime adapters, keyed by their stable Provider ID. */
    private val registeredAnimeProviders: Map<String, BuiltInAnimeProvider> = buildMap {
        require(animeProvider.descriptor.id.value == AnimeSourceCatalog.YINGHUA_ID) {
            "The primary anime provider must use the Yinghua ID."
        }
        put(AnimeSourceCatalog.YINGHUA_ID, animeProvider)
        additionalAnimeProviders.forEach { (sourceId, provider) ->
            require(sourceId == provider.descriptor.id.value) {
                "Anime Provider map key must match descriptor ID: $sourceId"
            }
            require(!containsKey(sourceId)) { "Duplicate anime Provider ID: $sourceId" }
            put(sourceId, provider)
        }
        bangumiBranchProvider?.let { provider ->
            require(!containsKey(AnimeSourceCatalog.BANGUMI_ID)) { "Duplicate anime Provider ID: bangumi" }
            put(AnimeSourceCatalog.BANGUMI_ID, provider)
        }
    }

    /** Independent selector for registered anime metadata adapters. */
    val animeSourceSettings = AnimeSourceSettingsStore(
        availableSourceIds = registeredAnimeProviders.keys,
    )

    val availableAnimeSources: List<AnimeSourceOption>
        get() = AnimeSourceCatalog.availableSources(animeSourceSettings.availableSourceIds)

    private val localAnimeCatalogCache = mutableMapOf<String, AnimeCatalogSnapshot>()
    private val localAnimeCatalogMutex = Mutex()

    init {
        copyProvider.bindMirrorSelection { mirrorSettings.state.value }
    }

    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "内置组合源（漫画·轻小说·动漫）",
        capabilities = setOf(
            ProviderCapability.CATALOG,
            ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL,
            ProviderCapability.CONTENT_STRUCTURE,
            ProviderCapability.MANGA_PAGES,
            ProviderCapability.NOVEL_CONTENT,
            ProviderCapability.FILTER_OPTIONS,
        ).let { baseCapabilities ->
            if (registeredAnimeProviders.values.any { source ->
                    source is PlaybackProvider &&
                        ProviderCapability.PLAYBACK in source.descriptor.capabilities
                }) baseCapabilities + ProviderCapability.PLAYBACK else baseCapabilities
        },
        supportedTypes = ContentType.entries.toSet(),
    )

    override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
        val page = route(request) { provider, branchRequest -> provider.catalog(branchRequest) }
        if (request.type == ContentType.ANIME && page.items.isNotEmpty()) {
            rememberLocalAnimeCatalogPage(animeSourceSettings.state.value.sourceId, page.items)
        }
        return page
    }

    private suspend fun rememberLocalAnimeCatalogPage(sourceId: String, items: List<WorkSummary>) {
        localAnimeCatalogMutex.withLock {
            val now = TimeSource.Monotonic.markNow()
            val cached = localAnimeCatalogCache[sourceId]?.takeIf {
                it.createdAt.elapsedNow() < LOCAL_CATALOG_CACHE_TTL
            }
            val combined = (cached?.items.orEmpty() + items)
                .filter { it.type == ContentType.ANIME }
                .distinctBy { it.id }
            if (combined.isNotEmpty()) {
                localAnimeCatalogCache[sourceId] = AnimeCatalogSnapshot(combined, now, cached?.expanded == true)
            }
        }
    }

    override suspend fun filterOptions(contentType: ContentType): ProviderFilterOptions = when (contentType) {
        ContentType.MANGA, ContentType.LIGHT_NOVEL -> copyProvider.filterOptions(contentType).copy(providerId = PROVIDER_ID)
        ContentType.ANIME -> {
            val selectedSourceId = animeSourceSettings.state.value.sourceId
            val source = activeAnimeProvider(selectedSourceId)
            val options = (source as? FilterOptionsProvider)?.filterOptions(contentType)
            options?.copy(providerId = PROVIDER_ID) ?: ProviderFilterOptions(PROVIDER_ID, contentType, emptyList())
        }
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())

        val remotePage = try {
            route(request) { provider, branchRequest -> provider.search(keyword, branchRequest) }
        } catch (failure: ProviderException) {
            if ((request.type == ContentType.ANIME || request.type == null) && request.cursor == null &&
                request.filters.isEmpty() && failure.reason == ProviderException.Reason.NOT_FOUND
            ) Page(emptyList()) else throw failure
        }
        // Local fuzzy matching is deliberately anime-only and only runs after a
        // successful first-page search with no active filters. It must never turn
        // a real upstream failure into a successful empty response or bypass filters.
        if ((request.type != null && request.type != ContentType.ANIME) || request.cursor != null || !request.filters.isEmpty()) {
            return remotePage
        }

        val sourceId = animeSourceSettings.state.value.sourceId
        // Bangumi already performs native keyword/relevance search. Scanning its
        // catalog again is redundant and breaks the selected adapter's request contract.
        if (sourceId == AnimeSourceCatalog.BANGUMI_ID) return remotePage
        val source = activeAnimeProvider(sourceId)
        val localCandidates = try {
            loadLocalAnimeCatalog(sourceId, source)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // A successful server search remains successful even if the optional
            // catalogue scan fails. Never replace either its hits or its empty
            // result with a misleading "source unavailable" state.
            emptyList()
        }
        val fuzzyMatches = AnimeLocalSearch.match(keyword, localCandidates, request.limit)
        val merged = (remotePage.items + fuzzyMatches).distinctBy { it.id }.take(request.limit)
        return Page(merged, nextCursor = remotePage.nextCursor)
    }

    private suspend fun loadLocalAnimeCatalog(
        sourceId: String,
        provider: BuiltInAnimeProvider,
    ): List<WorkSummary> {
        val cached = localAnimeCatalogMutex.withLock {
            localAnimeCatalogCache[sourceId]?.takeIf {
                it.createdAt.elapsedNow() < LOCAL_CATALOG_CACHE_TTL
            }
        }
        // Home normally warms only 20 items. Do not mistake that preview shelf for the
        // expanded local search index; build the larger snapshot once on demand.
        if (cached?.expanded == true) return cached.items

        val collected = mutableListOf<WorkSummary>()
        var cursor: String? = null
        for (pageIndex in 0 until LOCAL_CATALOG_SCAN_PAGES) {
            val page = provider.catalog(
                PageRequest(
                    limit = LOCAL_CATALOG_PAGE_SIZE,
                    cursor = cursor,
                    type = ContentType.ANIME,
                ),
            )
            collected += page.items.filter { it.type == ContentType.ANIME }
            cursor = page.nextCursor ?: break
        }
        return localAnimeCatalogMutex.withLock {
            val current = localAnimeCatalogCache[sourceId]?.takeIf {
                it.createdAt.elapsedNow() < LOCAL_CATALOG_CACHE_TTL
            }
            val snapshot = (current?.items.orEmpty() + collected)
                .filter { it.type == ContentType.ANIME }
                .distinctBy { it.id }
            localAnimeCatalogCache[sourceId] = AnimeCatalogSnapshot(snapshot, TimeSource.Monotonic.markNow(), expanded = true)
            snapshot
        }
    }

    private data class AnimeCatalogSnapshot(
        val items: List<WorkSummary>,
        val createdAt: TimeMark,
        val expanded: Boolean = false,
    )

    override suspend fun workDetail(contentId: ContentId): WorkDetail = when {
        contentId.value.startsWith("copymanga:") -> copyProvider.workDetail(contentId)
        else -> animeProviderForContentId(contentId).workDetail(contentId)
    }

    override suspend fun contentStructure(contentId: ContentId): ContentStructure = when {
        contentId.value.startsWith("copymanga:") -> copyProvider.contentStructure(contentId)
        else -> animeProviderForContentId(contentId).contentStructure(contentId)
    }

    /** Resolve an episode only through the source adapter that owns its work ID. */
    override suspend fun resolvePlayback(request: PlaybackRequest): PlaybackSource {
        val source = animeProviderForContentId(request.contentId)
        if (source !is PlaybackProvider || ProviderCapability.PLAYBACK !in source.descriptor.capabilities) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "当前动漫源尚未实现经过验证的播放地址解析。",
            )
        }
        return source.resolvePlayback(request)
    }

    override suspend fun mangaChapterContent(
        contentId: ContentId,
        chapterId: ChapterId,
    ): MangaChapterContent? {
        if (!contentId.value.startsWith("copymanga:manga:")) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "该作品不支持漫画页面内容。")
        }
        return copyProvider.mangaChapterContent(contentId, chapterId)
    }

    override suspend fun novelVolumeContent(
        contentId: ContentId,
        volumeId: VolumeId,
    ): NovelVolumeContent? {
        if (!contentId.value.startsWith("copymanga:novel:")) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "该作品不支持轻小说正文内容。")
        }
        return copyProvider.novelVolumeContent(contentId, volumeId)
    }

    fun close() {
        localAnimeCatalogCache.clear()
        copyProvider.close()
        registeredAnimeProviders.values.distinct()
            .filter { it !== bangumiBranchProvider }
            .forEach { it.close() }
        // BangumiProvider is owned and closed by App(), because it is also registered
        // as a standalone Provider for users who want to select it globally.
    }

    private fun animeProviderForContentId(contentId: ContentId): BuiltInAnimeProvider {
        val sourceId = contentId.value.substringBefore(':')
        return registeredAnimeProviders[sourceId] ?: throw ProviderException(
            ProviderException.Reason.NOT_FOUND,
            "内置数据源无法识别该作品 ID。",
        )
    }

    private fun activeAnimeProvider(sourceId: String): BuiltInAnimeProvider = registeredAnimeProviders[sourceId]
        ?: throw ProviderException(
            ProviderException.Reason.UNSUPPORTED_CAPABILITY,
            "当前动漫目录源尚未注册适配器。",
        )

    private suspend fun route(
        request: PageRequest,
        load: suspend (BuiltInBranchProvider, PageRequest) -> Page<WorkSummary>,
    ): Page<WorkSummary> {
        if (request.filters.providerId != null && request.filters.providerId != PROVIDER_ID) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "筛选项不属于内置 Provider。")
        }
        if (request.filters.contentType != null && request.filters.contentType != request.type) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "筛选项与请求内容类型不匹配。")
        }
        if (request.type == null && !request.filters.isEmpty()) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "请先选择漫画、轻小说或动漫，再应用对应数据源的筛选条件。",
            )
        }
        if (request.type != null) return routeSingle(request, load)
        // Snapshot the source ID and adapter together. A cursor may only be resumed
        // with the exact anime adapter that created it.
        val selectedAnimeSourceId = animeSourceSettings.state.value.sourceId
        val selectedAnimeProvider = activeAnimeProvider(selectedAnimeSourceId)
        val cursor = parseCombinedCursor(request.cursor, selectedAnimeSourceId)
        val copyActive = !cursor.copy.done
        val animeActive = !cursor.anime.done
        val copyLimit = when {
            !copyActive -> 0
            animeActive -> (request.limit + 1) / 2
            else -> request.limit
        }
        val animeLimit = when {
            !animeActive -> 0
            copyActive -> request.limit / 2
            else -> request.limit
        }

        return coroutineScope {
            // Catch branch failures inside each async child; otherwise coroutineScope cancels
            // the sibling before a healthy source can return partial results.
            val copyDeferred = if (copyLimit > 0) async {
                loadSafely(copyProvider, PageRequest(copyLimit, cursor.copy.value), load)
            } else null
            val animeDeferred = if (animeLimit > 0) async {
                loadSafely(selectedAnimeProvider, PageRequest(animeLimit, cursor.anime.value, ContentType.ANIME), load)
            } else null

            val copyResult = copyDeferred?.await()
            val animeResult = animeDeferred?.await()
            val copyPage = (copyResult as? BranchLoadResult.Success)?.page
            val animePage = (animeResult as? BranchLoadResult.Success)?.page
            val failures = listOfNotNull(
                (copyResult as? BranchLoadResult.Failure)?.error,
                (animeResult as? BranchLoadResult.Failure)?.error,
            )

            val copyItems = copyPage?.items.orEmpty()
            val animeItems = animePage?.items.orEmpty()
            val items = mutableListOf<WorkSummary>()
            var copyIndex = 0
            var animeIndex = 0
            while (items.size < request.limit && (copyIndex < copyItems.size || animeIndex < animeItems.size)) {
                if (copyIndex < copyItems.size && items.size < request.limit) items += copyItems[copyIndex++]
                if (animeIndex < animeItems.size && items.size < request.limit) items += animeItems[animeIndex++]
            }

            // Keep the failed branch cursor unchanged so a later page can retry it.
            // If neither source yields usable content, surface the failure rather than a false empty page.
            if (items.isEmpty() && failures.isNotEmpty()) {
                if (failures.size == 1) throw failures.single()
                throw ProviderException(
                    ProviderException.Reason.UNAVAILABLE,
                    "内置数据源的漫画/轻小说与动漫分支均暂时不可用。",
                    failures.first(),
                )
            }

            val nextCopy = when (copyResult) {
                is BranchLoadResult.Success -> BranchCursor(copyResult.page.nextCursor, copyResult.page.nextCursor == null)
                else -> cursor.copy
            }
            val nextAnime = when (animeResult) {
                is BranchLoadResult.Success -> BranchCursor(animeResult.page.nextCursor, animeResult.page.nextCursor == null)
                else -> cursor.anime
            }
            val nextCursor = if (items.isNotEmpty() && (!nextCopy.done || !nextAnime.done)) {
                "v2|s=$selectedAnimeSourceId|c=${nextCopy.encode()}|a=${nextAnime.encode()}"
            } else null
            Page(items.distinctBy { it.id }, nextCursor)
        }
    }

    private suspend fun loadSafely(
        provider: BuiltInBranchProvider,
        request: PageRequest,
        load: suspend (BuiltInBranchProvider, PageRequest) -> Page<WorkSummary>,
    ): BranchLoadResult = try {
        BranchLoadResult.Success(load(provider, request))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        BranchLoadResult.Failure(failure)
    }

    private suspend fun routeSingle(
        request: PageRequest,
        load: suspend (BuiltInBranchProvider, PageRequest) -> Page<WorkSummary>,
    ): Page<WorkSummary> {
        val type = requireNotNull(request.type)
        // An anime cursor is namespaced by its source ID. This prevents a cursor
        // from one site being resumed against another selected site.
        val animeSourceId = if (type == ContentType.ANIME) animeSourceSettings.state.value.sourceId else null
        val expectedPrefix = animeSourceId?.let { "anime:$it" } ?: "copy"
        val provider: BuiltInBranchProvider = if (animeSourceId != null) {
            activeAnimeProvider(animeSourceId)
        } else {
            copyProvider
        }
        if (type == ContentType.ANIME && !request.filters.isEmpty() && provider !is FilterOptionsProvider) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "当前动漫目录适配器未声明动态筛选能力。",
            )
        }
        val cursor = parseSingleCursor(request.cursor, expectedPrefix)
        if (cursor.done) return Page(emptyList())
        val branchRequest = PageRequest(
            limit = request.limit,
            cursor = cursor.value,
            type = type,
            filters = request.filters.copy(providerId = provider.descriptor.id, contentType = type),
        )
        val page = load(provider, branchRequest)
        val next = page.nextCursor?.let { "$expectedPrefix:${validateState(it)}" }
        return Page(page.items.filter { it.type == type }.distinctBy { it.id }, next)
    }

    private fun parseSingleCursor(raw: String?, expectedPrefix: String): BranchCursor {
        if (raw == null) return BranchCursor()
        val prefix = "$expectedPrefix:"
        if (!raw.startsWith(prefix)) throw invalidCursor()
        return when (val state = raw.removePrefix(prefix)) {
            "-" -> BranchCursor(done = true)
            else -> BranchCursor(validateState(state))
        }
    }

    private fun parseCombinedCursor(raw: String?, expectedAnimeSourceId: String): CombinedCursor {
        if (raw == null) return CombinedCursor()
        val parts = raw.split('|')
        if (parts.size != 4 || parts[0] != "v2" ||
            parts[1] != "s=$expectedAnimeSourceId" ||
            !parts[2].startsWith("c=") || !parts[3].startsWith("a=")
        ) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "分页游标与当前动漫目录源不匹配，请刷新目录后重试。",
            )
        }
        return CombinedCursor(
            decodeState(parts[2].removePrefix("c=")),
            decodeState(parts[3].removePrefix("a=")),
        )
    }

    private fun decodeState(state: String): BranchCursor = when (state) {
        "-" -> BranchCursor(done = true)
        "" -> BranchCursor()
        else -> BranchCursor(validateState(state))
    }

    private fun BranchCursor.encode(): String = when {
        done -> "-"
        value == null -> ""
        else -> validateState(value)
    }

    private fun validateState(value: String): String {
        if (value.isBlank() || value == "-" || value.length > 256 || value.any { it == '|' || it.isWhitespace() }) {
            throw invalidCursor()
        }
        return value
    }

    private fun invalidCursor(): ProviderException = ProviderException(
        ProviderException.Reason.INVALID_DATA,
        "内置数据源分页游标无效，请刷新目录后重试。",
    )

    private sealed interface BranchLoadResult {
        data class Success(val page: Page<WorkSummary>) : BranchLoadResult
        data class Failure(val error: Throwable) : BranchLoadResult
    }

    private data class BranchCursor(val value: String? = null, val done: Boolean = false)
    private data class CombinedCursor(val copy: BranchCursor = BranchCursor(), val anime: BranchCursor = BranchCursor())

    private class BangumiBranchAdapter(
        private val delegate: BangumiProvider,
    ) : BuiltInAnimeProvider, FilterOptionsProvider {
        override val descriptor: ProviderDescriptor = delegate.descriptor
        override suspend fun catalog(request: PageRequest): Page<WorkSummary> = delegate.catalog(request)
        override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> = delegate.search(query, request)
        override suspend fun workDetail(contentId: ContentId): WorkDetail = delegate.workDetail(contentId)
        override suspend fun contentStructure(contentId: ContentId): ContentStructure = delegate.workDetail(contentId).structure
        override suspend fun filterOptions(contentType: ContentType): ProviderFilterOptions = delegate.filterOptions(contentType)
    }

    companion object {
        val PROVIDER_ID = ProviderId("builtin")
        private const val LOCAL_CATALOG_PAGE_SIZE = 80
        private const val LOCAL_CATALOG_SCAN_PAGES = 2
        private val LOCAL_CATALOG_CACHE_TTL = 10.minutes
    }
}

private fun defaultAnimeProviders(): Map<String, BuiltInAnimeProvider> = listOf(
    AgeProvider(),
    OmoFunProvider(),
).associateBy { it.descriptor.id.value }
