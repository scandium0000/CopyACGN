package com.copyacgn.data.provider.omofun

import com.copyacgn.data.cloud.CloudChannel
import com.copyacgn.data.cloud.CloudEndpoint
import com.copyacgn.data.cloud.CloudNetwork
import com.copyacgn.data.cloud.NodeHealthTracker
import com.copyacgn.data.provider.BuiltInAnimeProvider
import com.copyacgn.data.provider.anime.DirectMediaSourceParser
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** OmoFun MacCMS metadata adapter with conservative direct-HTML5 media resolution. */
@OptIn(ExperimentalTime::class)
class OmoFunProvider(
    private val client: HttpClient = createDefaultClient(),
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : BuiltInAnimeProvider, PlaybackProvider {
    private val channel = CloudChannel(
        id = "omofun-public-html",
        endpoints = listOf(CloudEndpoint(SITE_ORIGIN)),
        headers = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to "$SITE_ORIGIN/",
        ),
    )
    private val network = CloudNetwork(client, NodeHealthTracker(clock), clock)
    private val requestMutex = Mutex()
    private var lastRequestAtMs = Long.MIN_VALUE

    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "OmoFun（公开网页目录）",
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
        requireFirstPage(request.cursor)
        return getHtml("/") { OmoFunHtmlParser.parseSummaries(it, baseUri = SITE_ORIGIN) }
            .let { Page(it.distinctBy(WorkSummary::id).take(request.limit.coerceIn(1, MAX_PAGE_SIZE))) }
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) return Page(emptyList())
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        requireFirstPage(request.cursor)
        val items = getHtml("/vod/search.html", mapOf("wd" to keyword), allowBlankResponse = true) {
            OmoFunHtmlParser.parseSummaries(it, allowEmpty = true, baseUri = SITE_ORIGIN)
        }
        return Page(items.distinctBy(WorkSummary::id).take(request.limit.coerceIn(1, MAX_PAGE_SIZE)))
    }

    override suspend fun workDetail(contentId: ContentId): WorkDetail {
        val workId = parseContentId(contentId)
        return getHtml("/vod/detail/$workId.html") {
            OmoFunHtmlParser.parseDetail(it, workId, baseUri = SITE_ORIGIN)
        }
    }

    override suspend fun contentStructure(contentId: ContentId): ContentStructure = workDetail(contentId).structure

    override suspend fun resolvePlayback(request: PlaybackRequest): PlaybackSource {
        val workId = parseContentId(request.contentId)
        val identity = request.requireEpisodeIdentity(PROVIDER_ID.value, workId)
        val path = "/vod/play/$workId/${identity.lineNumber}/${identity.episodeNumber}.html"
        val pageUrl = "$SITE_ORIGIN$path"
        return getHtml(path) { html ->
            DirectMediaSourceParser.parseHtml(
                html = html,
                baseUrl = pageUrl,
                referer = pageUrl,
                displayName = "OmoFun 公开播放源",
            )
        }
    }

    override fun close() = client.close()

    private suspend fun <T> getHtml(
        path: String,
        parameters: Map<String, String> = emptyMap(),
        allowBlankResponse: Boolean = false,
        parser: (String) -> T,
    ): T = requestMutex.withLock {
        val waitMs = lastRequestAtMs + MIN_REQUEST_INTERVAL_MS - clock()
        if (lastRequestAtMs != Long.MIN_VALUE && waitMs > 0) delay(waitMs)
        lastRequestAtMs = clock()
        network.getHtml(channel, path, parameters, allowBlankResponse, parser)
    }

    private fun requireFirstPage(cursor: String?) {
        if (cursor != null) throw ProviderException(
            ProviderException.Reason.UNSUPPORTED_CAPABILITY,
            "OmoFun 当前网页目录尚未确认分页规则。",
            allowEndpointFailover = false,
        )
    }

    private fun parseContentId(contentId: ContentId): String {
        val parts = contentId.value.split(':')
        if (parts.size != 3 || parts[0] != PROVIDER_ID.value || parts[1] != "anime" ||
            parts[2].isEmpty() || parts[2].length > 12 || parts[2].any { !it.isDigit() }
        ) throw ProviderException(ProviderException.Reason.NOT_FOUND, "作品不属于 OmoFun Provider。")
        return parts[2]
    }

    companion object {
        val PROVIDER_ID = ProviderId("omofun")
        const val SITE_ORIGIN = "https://omofun.in"
        private const val USER_AGENT = "CopyACGN/0.1 (public anime metadata reader)"
        private const val MAX_PAGE_SIZE = 100
        private const val MIN_REQUEST_INTERVAL_MS = 700L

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
