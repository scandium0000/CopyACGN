package com.copyacgn.data.provider.bangumi

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.network.DnsPolicy
import com.copyacgn.domain.network.EndpointProfile
import com.copyacgn.domain.network.FallbackPolicy
import com.copyacgn.domain.network.ProviderNetworkProfile
import com.copyacgn.domain.network.ProviderNetworkProfileValidator
import com.copyacgn.domain.network.ProxyPolicy
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.domain.provider.FilterGroup
import com.copyacgn.domain.provider.FilterOption
import com.copyacgn.domain.provider.FilterOptionsProvider
import com.copyacgn.domain.provider.FilterSelectionMode
import com.copyacgn.domain.provider.FilterTarget
import com.copyacgn.domain.provider.CatalogFilter
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.SearchProvider
import com.copyacgn.domain.provider.WorkDetailProvider
import com.copyacgn.domain.repository.ProviderNetworkSettingsRepository
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType as KtorContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.core.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Bangumi public v0 metadata adapter. It does not expose playback, private website APIs,
 * account credentials, or collection writes. Search uses Bangumi's currently experimental
 * POST /v0/search/subjects schema; upstream changes are treated as data-contract failures.
 */
@OptIn(ExperimentalTime::class)
class BangumiProvider(
    private val settingsRepository: ProviderNetworkSettingsRepository,
    private val client: HttpClient = createDefaultClient(),
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : CatalogProvider, SearchProvider, WorkDetailProvider, FilterOptionsProvider {
    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "Bangumi（公开动漫元数据）",
        capabilities = setOf(
            ProviderCapability.CATALOG,
            ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL,
            ProviderCapability.FILTER_OPTIONS,
            ProviderCapability.NETWORK_SETTINGS,
        ),
        supportedTypes = setOf(ContentType.ANIME),
    )

    private val cacheMutex = Mutex()
    private var cachedFilters: Pair<Long, BangumiTagOptions>? = null
    private val pageCache = mutableMapOf<String, CachedPage>()
    private val detailCache = mutableMapOf<String, CachedDetail>()

    override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "Bangumi metadata adapter only supports anime subjects.")
        }
        validateRequestFilter(request.filters)
        if (!request.filters.isEmpty()) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "Bangumi dynamic tags and sorting are available on search, not catalog browsing.")
        }
        val offset = parseOffset(request.cursor)
        val key = "catalog:$offset:${request.limit}"
        return cachedPage(key) {
            requestJson(
                path = "/v0/subjects",
                query = mapOf("type" to BANGUMI_ANIME_TYPE.toString(), "limit" to request.limit.toString(), "offset" to offset.toString()),
            ) { BangumiJsonParser.parsePage(it) }
        }
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        if (request.type != null && request.type != ContentType.ANIME) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "Bangumi metadata adapter only supports anime subjects.")
        }
        validateRequestFilter(request.filters)
        val offset = parseOffset(request.cursor)
        val selectedTags = request.filters.values(FilterDimension.GENRE).toList().sorted()
        val selectedMetaTags = request.filters.values(FilterDimension.META_TAG).toList().sorted()
        val sort = request.filters.values(FilterDimension.SORT).firstOrNull()?.takeIf { it in SORT_VALUES } ?: "match"
        val payload = buildJsonObject {
            put("keyword", keyword)
            put("sort", sort)
            put("filter", buildJsonObject {
                put("type", buildJsonArray { add(BANGUMI_ANIME_TYPE) })
                // Default to hiding adult subjects; no UI toggle is provided in this first release.
                put("nsfw", false)
                if (selectedTags.isNotEmpty()) put("tag", buildJsonArray { selectedTags.forEach { add(it) } })
                if (selectedMetaTags.isNotEmpty()) put("meta_tags", buildJsonArray { selectedMetaTags.forEach { add(it) } })
            })
        }.toString()
        val cacheKey = "search:$offset:${request.limit}:$payload"
        return cachedPage(cacheKey) {
            requestJson(
                path = "/v0/search/subjects",
                query = mapOf("limit" to request.limit.toString(), "offset" to offset.toString()),
                method = HttpMethod.Post,
                body = payload,
            ) { BangumiJsonParser.parsePage(it) }
        }
    }

    override suspend fun workDetail(contentId: ContentId): WorkDetail {
        val subjectId = parseContentId(contentId)
        cacheMutex.withLock {
            detailCache[subjectId]?.takeIf { it.expiresAtMs > clock() }?.let { return it.detail }
            detailCache.remove(subjectId)
        }
        val baseDetail = requestJson("/v0/subjects/$subjectId") { BangumiJsonParser.parseDetail(it, subjectId) }
        val credits = try {
            requestJson("/v0/subjects/$subjectId/persons") { BangumiJsonParser.parseCredits(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Related-person data is optional in the public API; keep the core subject usable.
            emptyList()
        }
        val loaded = baseDetail.copy(credits = credits)
        cacheMutex.withLock {
            if (detailCache.size >= MAX_CACHE_ENTRIES) detailCache.clear()
            detailCache[subjectId] = CachedDetail(loaded, clock() + DETAIL_CACHE_TTL_MS)
        }
        return loaded
    }

    override suspend fun filterOptions(contentType: ContentType): com.copyacgn.domain.provider.ProviderFilterOptions {
        if (contentType != ContentType.ANIME) {
            return com.copyacgn.domain.provider.ProviderFilterOptions(PROVIDER_ID, contentType, emptyList())
        }
        val now = clock()
        val counts = cacheMutex.withLock {
            cachedFilters?.takeIf { now - it.first < FILTER_CACHE_TTL_MS }?.second
        } ?: run {
            val page = requestJson(
                "/v0/subjects",
                mapOf("type" to BANGUMI_ANIME_TYPE.toString(), "limit" to FILTER_SAMPLE_LIMIT.toString(), "offset" to "0"),
            ) { BangumiJsonParser.parseTagOptions(it) }
            cacheMutex.withLock { cachedFilters = clock() to page }
            page
        }
        val genreOptions = counts.tags.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(MAX_FILTER_OPTIONS)
            // The count is only a sample-page frequency, not Bangumi's global tag count.
            // Do not display it as authoritative metadata.
            .map { FilterOption(value = it.key, label = it.key) }
        val metaTagOptions = counts.metaTags.sorted().take(MAX_FILTER_OPTIONS)
            .map { FilterOption(value = it, label = it) }
        return com.copyacgn.domain.provider.ProviderFilterOptions(
            providerId = PROVIDER_ID,
            contentType = ContentType.ANIME,
            targets = setOf(FilterTarget.SEARCH),
            groups = buildList {
                if (genreOptions.isNotEmpty()) {
                    add(FilterGroup(FilterDimension.GENRE, "用户标签", FilterSelectionMode.MULTI, genreOptions))
                }
                if (metaTagOptions.isNotEmpty()) {
                    add(FilterGroup(FilterDimension.META_TAG, "条目标签", FilterSelectionMode.MULTI, metaTagOptions))
                }
                add(
                    FilterGroup(
                        FilterDimension.SORT,
                        "排序方式",
                        FilterSelectionMode.SINGLE,
                        listOf(
                            FilterOption("match", "匹配度"),
                            FilterOption("heat", "收藏热度"),
                            FilterOption("rank", "排名"),
                            FilterOption("score", "评分"),
                        ),
                    ),
                )
            },
        )
    }

    fun close() = client.close()


    private suspend fun cachedPage(key: String, load: suspend () -> Page<WorkSummary>): Page<WorkSummary> {
        cacheMutex.withLock {
            pageCache[key]?.takeIf { it.expiresAtMs > clock() }?.let { return it.page }
            pageCache.remove(key)
        }
        val loaded = load()
        cacheMutex.withLock {
            if (pageCache.size >= MAX_CACHE_ENTRIES) pageCache.clear()
            pageCache[key] = CachedPage(loaded, clock() + PAGE_CACHE_TTL_MS)
        }
        return loaded
    }

    private suspend fun <T> requestJson(
        path: String,
        query: Map<String, String> = emptyMap(),
        method: HttpMethod = HttpMethod.Get,
        body: String? = null,
        parse: (String) -> T,
    ): T {
        require(path.startsWith("/") && !path.startsWith("//")) { "Bangumi request path must be local." }
        val profile = ProviderNetworkProfileValidator.validate(
            settingsRepository.get(PROVIDER_ID) ?: defaultProfile(),
        )
        if (profile.providerId != PROVIDER_ID) throw ProviderException(
            ProviderException.Reason.INVALID_DATA,
            "Network settings Provider ID does not match Bangumi.",
        )
        var lastFailure: Throwable? = null
        val candidates = profile.endpoints.filter { it.enabled }.sortedBy { it.priority }
        for (endpoint in candidates) {
            val startedAt = clock()
            try {
                val url = URLBuilder(endpoint.baseUrl).apply {
                    encodedPathSegments = path.trim('/').split('/')
                    query.forEach { (key, value) -> parameters.append(key, value) }
                }.buildString()
                val response = client.request(url) {
                    this.method = method
                    header(HttpHeaders.Accept, "application/json")
                    header(HttpHeaders.UserAgent, USER_AGENT)
                    if (body != null) {
                        contentType(KtorContentType.Application.Json)
                        setBody(body)
                    }
                }
                validateFinalOrigin(response, endpoint.baseUrl)
                if (!response.status.isSuccess()) {
                    response.bodyAsChannel().cancel()
                    throw statusFailure(response.status.value)
                }
                val text = response.readBoundedJson()
                val parsed = parse(text)
                // Elapsed time is intentionally not exposed as "healthy" unless data parses.
                @Suppress("UNUSED_VARIABLE") val verifiedLatencyMs = (clock() - startedAt).coerceAtLeast(0L)
                return parsed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ProviderException) {
                if (!failure.allowEndpointFailover || failure.reason !in RETRYABLE_REASONS) throw failure
                lastFailure = failure
            } catch (failure: Throwable) {
                lastFailure = failure
            }
        }
        throw ProviderException(
            ProviderException.Reason.UNAVAILABLE,
            "Bangumi public API is currently unavailable.",
            lastFailure,
        )
    }

    private fun validateFinalOrigin(response: HttpResponse, expectedBaseUrl: String) {
        val expected = io.ktor.http.Url(expectedBaseUrl)
        val actual = response.call.request.url
        if (actual.protocol.name != "https" ||
            !actual.host.equals(expected.host, ignoreCase = true) || actual.port != expected.port
        ) {
            response.bodyAsChannel().cancel()
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "Bangumi API redirected outside the configured HTTPS host.",
                allowEndpointFailover = false,
            )
        }
    }

    private fun statusFailure(status: Int): ProviderException {
        val (reason, retryable) = when (status) {
            401 -> ProviderException.Reason.UNAUTHORIZED to false
            403 -> ProviderException.Reason.FORBIDDEN to false
            404 -> ProviderException.Reason.NOT_FOUND to false
            429 -> ProviderException.Reason.RATE_LIMITED to false
            408 -> ProviderException.Reason.UNAVAILABLE to true
            in 500..599 -> ProviderException.Reason.UNAVAILABLE to true
            in 300..499 -> ProviderException.Reason.INVALID_DATA to false
            else -> ProviderException.Reason.UNAVAILABLE to false
        }
        return ProviderException(reason, "Bangumi public API returned HTTP $status.", allowEndpointFailover = retryable)
    }

    private suspend fun HttpResponse.readBoundedJson(): String {
        val channel = bodyAsChannel()
        try {
            val length = headers[HttpHeaders.ContentLength]?.toLongOrNull()
            if (length != null && length > MAX_RESPONSE_BYTES) {
                throw ProviderException(ProviderException.Reason.INVALID_DATA, "Bangumi response exceeded the size limit.", allowEndpointFailover = false)
            }
            val buffer = channel.readBuffer(MAX_RESPONSE_BYTES + 1L)
            if (buffer.size > MAX_RESPONSE_BYTES) {
                throw ProviderException(ProviderException.Reason.INVALID_DATA, "Bangumi response exceeded the size limit.", allowEndpointFailover = false)
            }
            return buffer.readText()
        } finally {
            channel.cancel()
        }
    }

    private fun validateRequestFilter(filter: CatalogFilter) {
        if (filter.providerId != null && filter.providerId != PROVIDER_ID) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "Filter belongs to another Provider.")
        }
        if (filter.contentType != null && filter.contentType != ContentType.ANIME) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "Bangumi metadata adapter only supports anime subjects.")
        }
        if (filter.selected.keys.any { it !in setOf(FilterDimension.GENRE, FilterDimension.META_TAG, FilterDimension.SORT) }) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "Filter contains an unsupported dimension.")
        }
        val sort = filter.values(FilterDimension.SORT)
        if (sort.size > 1 || sort.any { it !in SORT_VALUES }) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "Sort filter is invalid.")
        }
        val selectedTagCount = filter.values(FilterDimension.GENRE).size + filter.values(FilterDimension.META_TAG).size
        if (selectedTagCount > MAX_SELECTED_TAGS) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "Too many tag filters were selected.")
        }
    }

    private data class CachedPage(val page: Page<WorkSummary>, val expiresAtMs: Long)
    private data class CachedDetail(val detail: WorkDetail, val expiresAtMs: Long)

    private fun parseOffset(cursor: String?): Int {
        if (cursor == null) return 0
        val offset = cursor.toIntOrNull()
        if (offset == null || offset < 0 || offset > MAX_OFFSET) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "Bangumi pagination cursor is invalid.")
        }
        return offset
    }

    private fun parseContentId(contentId: ContentId): String {
        val parts = contentId.value.split(':')
        if (parts.size != 3 || parts[0] != PROVIDER_ID.value || parts[1] != "anime" ||
            parts[2].isEmpty() || parts[2].length > 10 || parts[2].any { !it.isDigit() }
        ) throw ProviderException(ProviderException.Reason.NOT_FOUND, "Work does not belong to Bangumi anime metadata.")
        return parts[2]
    }

    companion object {
        val PROVIDER_ID = ProviderId("bangumi")
        const val USER_AGENT = "CopyACGN/0.1 (https://github.com/scandium0000/CopyACGN)"
        private const val BANGUMI_ANIME_TYPE = 2
        private const val FILTER_SAMPLE_LIMIT = 100
        private const val MAX_FILTER_OPTIONS = 80
        private const val MAX_SELECTED_TAGS = 12
        private const val MAX_OFFSET = 100_000
        private const val MAX_RESPONSE_BYTES = 2_000_000L
        private const val FILTER_CACHE_TTL_MS = 30 * 60 * 1000L
        private const val PAGE_CACHE_TTL_MS = 90 * 1000L
        private const val DETAIL_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val MAX_CACHE_ENTRIES = 64
        private val SORT_VALUES = setOf("match", "heat", "rank", "score")
        private val RETRYABLE_REASONS = setOf(ProviderException.Reason.UNAVAILABLE)

        fun defaultProfile(): ProviderNetworkProfile = ProviderNetworkProfile(
            providerId = PROVIDER_ID,
            displayName = "Bangumi 公开 API",
            apiBaseUrl = "https://api.bgm.tv",
            allowedHosts = setOf("api.bgm.tv"),
            imageHosts = emptySet(),
            endpoints = listOf(EndpointProfile("bangumi-public-api", "https://api.bgm.tv", priority = 0)),
            proxyPolicy = ProxyPolicy.SYSTEM,
            dnsPolicy = DnsPolicy.SYSTEM,
            fallbackPolicy = FallbackPolicy.DISABLED,
            healthPath = "/v0/subjects",
        )

        private fun createDefaultClient() = HttpClient {
            followRedirects = false
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 12_000
                connectTimeoutMillis = 5_000
                socketTimeoutMillis = 10_000
            }
        }
    }
}
