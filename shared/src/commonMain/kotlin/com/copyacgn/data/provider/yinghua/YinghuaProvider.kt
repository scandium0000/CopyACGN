package com.copyacgn.data.provider.yinghua

import com.copyacgn.data.cloud.CloudNetwork
import com.copyacgn.data.cloud.NodeHealthTracker
import com.copyacgn.data.provider.BuiltInBranchProvider
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.ContentStructureProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.WorkDetailProvider
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Public HTML metadata only. No player scripts, media extraction, cookies or access-control bypass. */
@OptIn(ExperimentalTime::class)
class YinghuaProvider(
    private val client: HttpClient = createDefaultClient(),
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : BuiltInBranchProvider, WorkDetailProvider, ContentStructureProvider {
    override val descriptor = ProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "樱花动漫（公开网页目录）",
        capabilities = setOf(
            ProviderCapability.CATALOG,
            ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL,
            ProviderCapability.CONTENT_STRUCTURE,
        ),
        supportedTypes = setOf(ContentType.ANIME),
    )
    private val network = CloudNetwork(client, NodeHealthTracker(clock), clock)
    private val requestMutex = Mutex()
    private var lastRequestAtMs = Long.MIN_VALUE

    override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) return Page(emptyList())
        val offset = parseOffset(request.cursor)
        val all = get("/", parser = { YinghuaHtmlParser.parseSummaries(it) })
        return all.page(offset, request.limit)
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        if (request.type != null && request.type != ContentType.ANIME) return Page(emptyList())
        val keyword = query.trim()
        if (keyword.isEmpty()) return Page(emptyList())
        val offset = parseOffset(request.cursor)
        val all = get("/u/", mapOf("wd" to keyword)) {
            YinghuaHtmlParser.parseSummaries(it, allowEmpty = true)
        }
        return all.page(offset, request.limit)
    }

    override suspend fun workDetail(contentId: ContentId): WorkDetail {
        val workId = parseContentId(contentId)
        return get("/p/$workId/", parser = { YinghuaHtmlParser.parseDetail(it, workId) })
    }

    override suspend fun contentStructure(contentId: ContentId): ContentStructure = workDetail(contentId).structure

    fun close() = client.close()

    private suspend fun <T> get(
        path: String,
        parameters: Map<String, String> = emptyMap(),
        parser: (String) -> T,
    ): T = requestMutex.withLock {
        val waitMs = lastRequestAtMs + MIN_REQUEST_INTERVAL_MS - clock()
        if (lastRequestAtMs != Long.MIN_VALUE && waitMs > 0) delay(waitMs)
        lastRequestAtMs = clock()
        network.getHtml(YinghuaEndpoints.channel, path, parameters, parser)
    }

    private fun parseOffset(raw: String?): Int {
        if (raw == null) return 0
        val offset = raw.toIntOrNull()
        if (offset == null || offset < 0) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "樱花动漫分页游标无效。")
        }
        return offset
    }

    private fun List<WorkSummary>.page(offset: Int, limit: Int): Page<WorkSummary> {
        if (offset > size) throw ProviderException(ProviderException.Reason.INVALID_DATA, "樱花动漫分页游标超出当前结果范围。")
        val items = drop(offset).take(limit)
        val next = offset + items.size
        return Page(items, if (next < size && items.isNotEmpty()) next.toString() else null)
    }

    private fun parseContentId(contentId: ContentId): String {
        val parts = contentId.value.split(':')
        if (parts.size != 3 || parts[0] != PROVIDER_ID.value || parts[1] != "anime" ||
            parts[2].isEmpty() || parts[2].length > 10 || parts[2].any { !it.isDigit() }
        ) {
            throw ProviderException(ProviderException.Reason.NOT_FOUND, "作品不属于樱花动漫 Provider。")
        }
        return parts[2]
    }

    companion object {
        val PROVIDER_ID = ProviderId("yinghua")
        private const val MIN_REQUEST_INTERVAL_MS = 800L
        private fun createDefaultClient() = HttpClient {
            install(HttpTimeout) {
                requestTimeoutMillis = 12_000
                connectTimeoutMillis = 5_000
                socketTimeoutMillis = 10_000
            }
        }
    }
}
