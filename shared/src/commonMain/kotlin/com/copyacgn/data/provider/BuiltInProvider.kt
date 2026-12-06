package com.copyacgn.data.provider

import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.data.provider.yinghua.YinghuaProvider
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.FilterOptionsProvider
import com.copyacgn.domain.provider.ProviderFilterOptions
import com.copyacgn.domain.provider.ContentStructureProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.SearchProvider
import com.copyacgn.domain.provider.WorkDetailProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

interface BuiltInBranchProvider : CatalogProvider, SearchProvider

/** Development default: manga mirrors plus the confirmed public anime HTML source. */
class BuiltInProvider(
    private val copyProvider: CopyMangaProvider = CopyMangaProvider(),
    private val animeProvider: YinghuaProvider = YinghuaProvider(),
) : CatalogProvider, SearchProvider, WorkDetailProvider, ContentStructureProvider, FilterOptionsProvider {
    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "内置镜像站（漫画·轻小说·动漫）",
        capabilities = setOf(
            ProviderCapability.CATALOG,
            ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL,
            ProviderCapability.CONTENT_STRUCTURE,
            ProviderCapability.FILTER_OPTIONS,
        ),
        supportedTypes = ContentType.entries.toSet(),
    )

    override suspend fun catalog(request: PageRequest): Page<WorkSummary> = route(request) { provider, branchRequest ->
        provider.catalog(branchRequest)
    }

    override suspend fun filterOptions(contentType: ContentType): ProviderFilterOptions = when (contentType) {
        ContentType.MANGA, ContentType.LIGHT_NOVEL -> copyProvider.filterOptions(contentType).copy(providerId = PROVIDER_ID)
        ContentType.ANIME -> ProviderFilterOptions(PROVIDER_ID, contentType, emptyList())
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        return route(request) { provider, branchRequest -> provider.search(keyword, branchRequest) }
    }

    override suspend fun workDetail(contentId: ContentId): WorkDetail = when {
        contentId.value.startsWith("copymanga:") -> copyProvider.workDetail(contentId)
        contentId.value.startsWith("yinghua:") -> animeProvider.workDetail(contentId)
        else -> throw ProviderException(ProviderException.Reason.NOT_FOUND, "内置数据源无法识别该作品 ID。")
    }

    override suspend fun contentStructure(contentId: ContentId): ContentStructure = when {
        contentId.value.startsWith("copymanga:") -> copyProvider.contentStructure(contentId)
        contentId.value.startsWith("yinghua:") -> animeProvider.contentStructure(contentId)
        else -> throw ProviderException(ProviderException.Reason.NOT_FOUND, "内置数据源无法识别该作品 ID。")
    }

    fun close() {
        copyProvider.close()
        animeProvider.close()
    }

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
        val cursor = parseCombinedCursor(request.cursor)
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
                loadSafely(animeProvider, PageRequest(animeLimit, cursor.anime.value, ContentType.ANIME), load)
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
                "v1|c=${nextCopy.encode()}|a=${nextAnime.encode()}"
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
        val expectedPrefix = if (type == ContentType.ANIME) "anime" else "copy"
        if (type == ContentType.ANIME && !request.filters.isEmpty()) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "当前动漫目录适配器未声明动态筛选能力。",
            )
        }
        val cursor = parseSingleCursor(request.cursor, expectedPrefix)
        if (cursor.done) return Page(emptyList())
        val provider: BuiltInBranchProvider = if (type == ContentType.ANIME) animeProvider else copyProvider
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

    private fun parseCombinedCursor(raw: String?): CombinedCursor {
        if (raw == null) return CombinedCursor()
        val parts = raw.split('|')
        if (parts.size != 3 || parts[0] != "v1" ||
            !parts[1].startsWith("c=") || !parts[2].startsWith("a=")
        ) throw invalidCursor()
        return CombinedCursor(decodeState(parts[1].removePrefix("c=")), decodeState(parts[2].removePrefix("a=")))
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
        "内置数据源分页游标无效。",
    )

    private sealed interface BranchLoadResult {
        data class Success(val page: Page<WorkSummary>) : BranchLoadResult
        data class Failure(val error: Throwable) : BranchLoadResult
    }

    private data class BranchCursor(val value: String? = null, val done: Boolean = false)
    private data class CombinedCursor(val copy: BranchCursor = BranchCursor(), val anime: BranchCursor = BranchCursor())

    companion object {
        val PROVIDER_ID = ProviderId("builtin")
    }
}
