package com.copyacgn.data.provider.age

import com.copyacgn.data.cloud.CloudChannel
import com.copyacgn.data.cloud.CloudEndpoint
import com.copyacgn.data.cloud.CloudNetwork
import com.copyacgn.data.cloud.NodeHealthTracker
import com.copyacgn.data.provider.BuiltInAnimeProvider
import com.copyacgn.data.provider.anime.requireEpisodeIdentity
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.PlaybackProvider
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** AGE public JSON catalog adapter with a direct-HTTPS playlist resolver; opaque player tokens are rejected. */
@OptIn(ExperimentalTime::class)
class AgeProvider(
    private val client: HttpClient = createDefaultClient(),
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : BuiltInAnimeProvider, PlaybackProvider {
    private val channel = CloudChannel(
        id = "age-public-json",
        endpoints = listOf(CloudEndpoint(API_ORIGIN)),
        headers = mapOf("User-Agent" to USER_AGENT),
    )
    private val network = CloudNetwork(client, NodeHealthTracker(clock), clock)
    private val requestMutex = Mutex()
    private var lastRequestAtMs = Long.MIN_VALUE

    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "AGE 动漫（公开 JSON 目录）",
        capabilities = setOf(
            ProviderCapability.CATALOG,
            ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL,
            ProviderCapability.CONTENT_STRUCTURE,
            ProviderCapability.PLAYBACK,
        ),
        supportedTypes = setOf(ContentType.ANIME),
    )

    override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) return Page(emptyList())
        val page = parsePageCursor(request.cursor)
        val size = request.limit.coerceIn(1, MAX_PAGE_SIZE)
        return requestJson("/v2/catalog", catalogParameters(page, size)) { AgeJsonParser.parseCatalog(it, size, page) }
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) return Page(emptyList())
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        val page = parsePageCursor(request.cursor)
        val size = request.limit.coerceIn(1, MAX_PAGE_SIZE)
        return requestJson("/v2/search", mapOf("query" to keyword, "page" to page.toString())) {
            AgeJsonParser.parseSearch(it, size, page)
        }
    }

    override suspend fun workDetail(contentId: ContentId): WorkDetail {
        val workId = parseContentId(contentId)
        return requestJson("/v2/detail/$workId") { AgeJsonParser.parseDetail(it, workId) }
    }

    override suspend fun contentStructure(contentId: ContentId): ContentStructure = workDetail(contentId).structure

    override suspend fun resolvePlayback(request: PlaybackRequest): PlaybackSource {
        val workId = parseContentId(request.contentId)
        val identity = request.requireEpisodeIdentity(PROVIDER_ID.value, workId)
        return requestJson("/v2/detail/$workId") {
            AgeJsonParser.parsePlayback(it, workId, identity.lineNumber, identity.episodeNumber)
        }
    }

    override fun close() = client.close()

    private suspend fun <T> requestJson(
        path: String,
        parameters: Map<String, String> = emptyMap(),
        parser: (String) -> T,
    ): T = requestMutex.withLock {
        val waitMs = lastRequestAtMs + MIN_REQUEST_INTERVAL_MS - clock()
        if (lastRequestAtMs != Long.MIN_VALUE && waitMs > 0) kotlinx.coroutines.delay(waitMs)
        lastRequestAtMs = clock()
        network.getJson(channel, path, parameters, parser)
    }

    private fun catalogParameters(page: Int, size: Int) = mapOf(
        "genre" to "all",
        "label" to "all",
        "letter" to "all",
        "year" to "all",
        "season" to "all",
        "status" to "all",
        "resource" to "all",
        "region" to "all",
        "order" to "time",
        "page" to page.toString(),
        "size" to size.toString(),
    )

    private fun parsePageCursor(cursor: String?): Int {
        if (cursor == null) return 1
        val page = cursor.toIntOrNull()
        if (page == null || page !in 1..MAX_PAGE_NUMBER) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "AGE 分页游标无效，请刷新目录后重试。")
        }
        return page
    }

    private fun parseContentId(contentId: ContentId): String {
        val parts = contentId.value.split(':')
        if (parts.size != 3 || parts[0] != PROVIDER_ID.value || parts[1] != "anime" ||
            parts[2].isEmpty() || parts[2].length > 12 || parts[2].any { !it.isDigit() }
        ) throw ProviderException(ProviderException.Reason.NOT_FOUND, "作品不属于 AGE 动漫 Provider。")
        return parts[2]
    }

    companion object {
        val PROVIDER_ID = ProviderId("age")
        const val API_ORIGIN = "https://api.agedm.io"
        const val MOBILE_SITE_ORIGIN = "https://m.agedm.io"
        private const val USER_AGENT = "CopyACGN/0.1 (public anime metadata reader)"
        private const val MAX_PAGE_SIZE = 100
        private const val MAX_PAGE_NUMBER = 100_000
        private const val MIN_REQUEST_INTERVAL_MS = 500L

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
