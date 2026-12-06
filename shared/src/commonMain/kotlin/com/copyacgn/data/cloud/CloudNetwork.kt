package com.copyacgn.data.cloud

import com.copyacgn.domain.provider.ProviderException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An HTTPS origin. Paths, credentials and query strings are deliberately excluded. */
data class CloudEndpoint(val baseUrl: String) {
    init {
        val value = baseUrl.trim().trimEnd('/')
        require(value.startsWith("https://")) { "Cloud endpoints must use HTTPS." }
        require(!value.substringAfter("https://").substringBefore('/').contains('@')) {
            "Cloud endpoints must not contain user information."
        }
        val parsed = Url(value)
        require(parsed.protocol.name == "https" && parsed.host.isNotBlank()) {
            "Cloud endpoint must contain a valid HTTPS host."
        }
        require(parsed.encodedPath.isEmpty() || parsed.encodedPath == "/") {
            "Cloud endpoint must not contain a path."
        }
        require(parsed.parameters.isEmpty()) { "Cloud endpoint must not contain query parameters." }
    }

    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')
}

data class CloudChannel(
    val id: String,
    val endpoints: List<CloudEndpoint>,
    val maxCandidates: Int = minOf(3, endpoints.size),
    val headers: Map<String, String> = emptyMap(),
) {
    init {
        require(id.isNotBlank()) { "Channel ID must not be blank." }
        require(endpoints.isNotEmpty()) { "A channel requires at least one endpoint." }
        require(endpoints.distinctBy { it.normalizedBaseUrl }.size == endpoints.size) {
            "Channel endpoints must be unique."
        }
        require(maxCandidates in 1..endpoints.size) { "Candidate limit is outside the channel range." }
        require(headers.keys.none { it.equals(HttpHeaders.Authorization, ignoreCase = true) || it.equals(HttpHeaders.Cookie, ignoreCase = true) }) {
            "Catalog channels must not carry authorization or cookie headers."
        }
    }
}

data class EndpointHealth(
    val failureCount: Int = 0,
    val cooldownUntilMs: Long = 0L,
    val lastLatencyMs: Long? = null,
)

/**
 * Orders endpoints using business-verified latency and failure cooldowns.
 * A node is marked healthy only after its response has passed the caller's parser.
 */
class NodeHealthTracker(
    private val clock: () -> Long,
    private val failureCooldownMs: Long = 120_000L,
) {
    private val mutex = Mutex()
    private val healthByEndpoint = mutableMapOf<String, EndpointHealth>()

    suspend fun orderedEndpoints(channel: CloudChannel): List<CloudEndpoint> = mutex.withLock {
        val now = clock()
        val ranked = channel.endpoints.sortedWith(
            compareBy<CloudEndpoint> { healthByEndpoint[it.normalizedBaseUrl]?.lastLatencyMs ?: Long.MAX_VALUE }
                .thenBy { it.normalizedBaseUrl },
        )
        val available = ranked.filterNot { endpoint ->
            (healthByEndpoint[endpoint.normalizedBaseUrl]?.cooldownUntilMs ?: 0L) > now
        }
        val coolingDown = ranked.filter { endpoint ->
            (healthByEndpoint[endpoint.normalizedBaseUrl]?.cooldownUntilMs ?: 0L) > now
        }
        (available + coolingDown).take(channel.maxCandidates)
    }

    suspend fun markSuccess(endpoint: CloudEndpoint, latencyMs: Long) {
        mutex.withLock {
            val previous = healthByEndpoint[endpoint.normalizedBaseUrl]
            val previousLatency = previous?.lastLatencyMs
            val smoothedLatency = if (previousLatency == null) {
                latencyMs.coerceAtLeast(0L)
            } else {
                (previousLatency * 3 + latencyMs.coerceAtLeast(0L)) / 4
            }
            healthByEndpoint[endpoint.normalizedBaseUrl] = EndpointHealth(lastLatencyMs = smoothedLatency)
        }
    }

    suspend fun markFailure(endpoint: CloudEndpoint) {
        mutex.withLock {
            val key = endpoint.normalizedBaseUrl
            val previous = healthByEndpoint[key] ?: EndpointHealth()
            healthByEndpoint[key] = previous.copy(
                failureCount = previous.failureCount + 1,
                cooldownUntilMs = clock() + failureCooldownMs,
            )
        }
    }

    suspend fun snapshot(endpoint: CloudEndpoint): EndpointHealth = mutex.withLock {
        healthByEndpoint[endpoint.normalizedBaseUrl] ?: EndpointHealth()
    }
}

/** Bounded sequential failover for untrusted cloud JSON and HTML metadata. */
class CloudNetwork(
    private val client: HttpClient,
    private val health: NodeHealthTracker,
    private val clock: () -> Long,
) {
    suspend fun <T> getJson(
        channel: CloudChannel,
        path: String,
        parameters: Map<String, String> = emptyMap(),
        parser: (String) -> T,
    ): T = getText(channel, path, parameters, "application/json", MAX_METADATA_CHARS, parser)

    suspend fun <T> getHtml(
        channel: CloudChannel,
        path: String,
        parameters: Map<String, String> = emptyMap(),
        parser: (String) -> T,
    ): T = getText(channel, path, parameters, "text/html,application/xhtml+xml", MAX_HTML_CHARS, parser)

    private suspend fun <T> getText(
        channel: CloudChannel,
        path: String,
        parameters: Map<String, String>,
        accept: String,
        maxChars: Int,
        parser: (String) -> T,
    ): T {
        require(path.startsWith("/") && !path.startsWith("//")) { "Request path must be absolute and local." }
        val candidates = health.orderedEndpoints(channel)
        var lastFailure: Throwable? = null

        for (endpoint in candidates) {
            val startedAt = clock()
            try {
                val url = URLBuilder(endpoint.normalizedBaseUrl).apply {
                    encodedPathSegments = path.trim('/').split('/')
                    parameters.forEach { (key, value) -> this.parameters.append(key, value) }
                }.buildString()
                val response = client.get(url) {
                    header(HttpHeaders.Accept, accept)
                    channel.headers.forEach { (key, value) -> header(key, value) }
                }
                val body = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    throw statusException(response.status, body)
                }
                if (body.isBlank()) {
                    throw ProviderException(ProviderException.Reason.UNAVAILABLE, "云端返回了空响应。")
                }
                if (body.length > maxChars) {
                    throw ProviderException(ProviderException.Reason.INVALID_DATA, "云端响应超过当前内容大小上限。")
                }

                // Parsing is inside the health boundary: HTTP reachability alone is not success.
                val result = parser(body)
                health.markSuccess(endpoint, clock() - startedAt)
                return result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ProviderException) {
                if (failure.reason !in FAILOVER_REASONS || !failure.allowEndpointFailover) throw failure
                lastFailure = failure
                health.markFailure(endpoint)
            } catch (failure: Throwable) {
                lastFailure = failure
                health.markFailure(endpoint)
            }
        }

        throw ProviderException(
            ProviderException.Reason.UNAVAILABLE,
            "云端通道 ${channel.id} 暂不可用，已尝试 ${candidates.size} 个节点。",
            lastFailure,
        )
    }

    private fun statusException(status: HttpStatusCode, body: String): ProviderException {
        val reason = when (status.value) {
            401, 403 -> ProviderException.Reason.UNAUTHORIZED
            404 -> ProviderException.Reason.NOT_FOUND
            429 -> ProviderException.Reason.RATE_LIMITED
            else -> ProviderException.Reason.UNAVAILABLE
        }
        val contentTypeHint = if (body.trimStart().startsWith("<")) "，节点返回了网页而非数据" else ""
        return ProviderException(reason, "云端请求失败（HTTP ${status.value}）$contentTypeHint。")
    }

    companion object {
        private const val MAX_METADATA_CHARS = 4_000_000
        private const val MAX_HTML_CHARS = 1_500_000
        private val FAILOVER_REASONS = setOf(
            ProviderException.Reason.UNAVAILABLE,
            ProviderException.Reason.INVALID_DATA,
        )
    }
}
