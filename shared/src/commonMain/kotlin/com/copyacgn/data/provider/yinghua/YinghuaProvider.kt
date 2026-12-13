package com.copyacgn.data.provider.yinghua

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

/**
 * Sakura-layout public HTML catalog adapter and direct-media resolver.
 * Catalog/detail parsing reads metadata only. resolvePlayback follows the selected
 * episode page and accepts only explicitly declared public HTML5 video/source URLs.
 * It does not inspect player scripts, recurse into iframe embeds, send cookies,
 * or bypass access controls.
 *
 * Production wiring uses this adapter only for Yinghua. A source whose public
 * HTML does not match the Sakura layout fails closed with INVALID_DATA instead
 * of returning fabricated or partially guessed records.
 */
private data class AnimeSourceConfig(
    val sourceId: String,
    val sourceName: String,
    val baseUrl: String,
)

@OptIn(ExperimentalTime::class)
class SakuraCompatibleAnimeProvider private constructor(
    config: AnimeSourceConfig,
    private val client: HttpClient,
    private val clock: () -> Long,
) : BuiltInAnimeProvider, PlaybackProvider {
    private val sourceId = config.sourceId
    private val sourceName = config.sourceName
    private val baseUrl = config.baseUrl

    /** Keep the original Sakura constructor API used by existing tests and wiring. */
    constructor(
        client: HttpClient = createDefaultClient(),
        clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    ) : this(
        AnimeSourceConfig("yinghua", "樱花动漫", "https://yinghuadongman.org.cn"),
        client,
        clock,
    )

    /** Configure an explicit origin for isolated parser and routing tests. */
    constructor(
        sourceId: String,
        sourceName: String,
        baseUrl: String,
        client: HttpClient = createDefaultClient(),
        clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    ) : this(AnimeSourceConfig(sourceId, sourceName, baseUrl), client, clock)

    init {
        require(sourceId.matches(Regex("^[a-z0-9_-]{2,32}$"))) { "Anime source ID is invalid." }
        require(sourceName.isNotBlank()) { "Anime source name must not be blank." }
    }

    override val descriptor = ProviderDescriptor(
        id = ProviderId(sourceId),
        displayName = "$sourceName（公开网页目录）",
        capabilities = setOf(
            ProviderCapability.CATALOG,
            ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL,
            ProviderCapability.CONTENT_STRUCTURE,
            ProviderCapability.PLAYBACK,
        ),
        supportedTypes = setOf(ContentType.ANIME),
    )

    private val channel = YinghuaEndpoints.forSource(sourceId, baseUrl)
    private val network = CloudNetwork(client, NodeHealthTracker(clock), clock)
    private val requestMutex = Mutex()
    private var lastRequestAtMs = Long.MIN_VALUE

    override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) return Page(emptyList())
        requireFirstPage(request.cursor)
        val all = get("/") { html ->
            YinghuaHtmlParser.parseSummaries(html, sourceId = sourceId, sourceName = sourceName, baseUri = baseUrl)
        }
        // No pagination contract is assumed from the Sakura implementation.
        return Page(all.distinctBy { it.id }.take(request.limit), nextCursor = null)
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) return Page(emptyList())
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        requireFirstPage(request.cursor)
        val all = get("/u/", mapOf("wd" to keyword), allowBlankResponse = true) { html ->
            YinghuaHtmlParser.parseSummaries(
                html,
                allowEmpty = true,
                sourceId = sourceId,
                sourceName = sourceName,
                baseUri = baseUrl,
            )
        }
        return Page(all.distinctBy { it.id }.take(request.limit), nextCursor = null)
    }

    override suspend fun workDetail(contentId: ContentId): WorkDetail {
        val workId = parseContentId(contentId)
        return get("/p/$workId/") { html ->
            YinghuaHtmlParser.parseDetail(
                html,
                expectedWorkId = workId,
                sourceId = sourceId,
                sourceName = sourceName,
                baseUri = baseUrl,
            )
        }
    }

    override suspend fun contentStructure(contentId: ContentId): ContentStructure = workDetail(contentId).structure

    override suspend fun resolvePlayback(request: PlaybackRequest): PlaybackSource {
        val workId = parseContentId(request.contentId)
        val identity = request.requireEpisodeIdentity(sourceId, workId)
        val path = validateEpisodePath(request.providerPath, workId, identity.lineNumber, identity.episodeNumber)
        val pageUrl = baseUrl.trimEnd('/') + path
        val episodeHtml = get(path) { it }

        try {
            return DirectMediaSourceParser.parseHtml(
                html = episodeHtml,
                baseUrl = pageUrl,
                referer = pageUrl,
                displayName = "$sourceName 公开播放源",
            )
        } catch (failure: ProviderException) {
            if (failure.reason != ProviderException.Reason.UNSUPPORTED_CAPABILITY) throw failure
            val playerFrame = DirectMediaSourceParser.findPublicPlayerFrame(episodeHtml, pageUrl) ?: throw failure
            return network.getExternalHtml(playerFrame, pageUrl) { frameHtml ->
                DirectMediaSourceParser.parseHtml(
                    html = frameHtml,
                    baseUrl = playerFrame,
                    referer = playerFrame,
                    displayName = "$sourceName 公开 HLS 播放源",
                )
            }
        }
    }

    private fun validateEpisodePath(raw: String?, workId: String, line: Int, episode: Int): String {
        val path = raw?.trim()?.takeIf { it.startsWith("/") && !it.startsWith("//") && it.length <= 2_048 }
            ?: throw ProviderException(ProviderException.Reason.INVALID_DATA, "当前分集没有保存樱花详情页提供的真实分集链接，请返回详情页刷新后重试。", allowEndpointFailover = false)
        val route = path.substringBefore('?').substringBefore('#')
        val allowed = setOf("/v/$workId-$line-$episode", "/v/$workId-$line-$episode/")
        if (route !in allowed || path.any { it.isWhitespace() || it.code < 0x20 }) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "樱花分集链接与当前作品、线路或集数不匹配。", allowEndpointFailover = false)
        }
        return route
    }

    override fun close() = client.close()

    private suspend fun <T> get(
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
        if (cursor != null) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "当前 $sourceName 适配器尚未启用服务端分页。",
                allowEndpointFailover = false,
            )
        }
    }

    private fun parseContentId(contentId: ContentId): String {
        val parts = contentId.value.split(':')
        if (parts.size != 3 || parts[0] != sourceId || parts[1] != "anime" ||
            parts[2].isEmpty() || parts[2].length > 10 || parts[2].any { !it.isDigit() }
        ) {
            throw ProviderException(ProviderException.Reason.NOT_FOUND, "作品不属于 $sourceName Provider。")
        }
        return parts[2]
    }

    companion object {
        val PROVIDER_ID = ProviderId("yinghua")
        private const val MIN_REQUEST_INTERVAL_MS = 800L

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

/** Backward-compatible name used by the existing Sakura provider tests and wiring. */
typealias YinghuaProvider = SakuraCompatibleAnimeProvider
