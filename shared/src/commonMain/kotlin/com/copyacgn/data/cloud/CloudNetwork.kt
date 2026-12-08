package com.copyacgn.data.cloud

import com.copyacgn.domain.provider.ProviderException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.core.readText
import io.ktor.utils.io.charsets.Charsets as KtorCharsets
import io.ktor.utils.io.charsets.forName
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
        require(parsed.parameters.isEmpty() && parsed.fragment.isEmpty()) {
            "Cloud endpoint must not contain query parameters or fragments."
        }
        require(parsed.user.isNullOrEmpty() && parsed.password.isNullOrEmpty()) {
            "Cloud endpoint must not contain credentials."
        }
    }

    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')
}

data class CloudChannel(
    val id: String,
    val endpoints: List<CloudEndpoint>,
    val maxCandidates: Int = minOf(3, endpoints.size),
    val headers: Map<String, String> = emptyMap(),
    val preferFirstEndpoint: Boolean = false,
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
        val latencyRanked = channel.endpoints.sortedWith(
            compareBy<CloudEndpoint> { healthByEndpoint[it.normalizedBaseUrl]?.lastLatencyMs ?: Long.MAX_VALUE }
                .thenBy { it.normalizedBaseUrl },
        )
        // Only channels that explicitly opt in may pin their first endpoint.
        // All other Providers keep the original health/latency ordering.
        val ranked = if (channel.preferFirstEndpoint) {
            val preferred = channel.endpoints.first()
            // Keep the configured fallback order when latency is unknown/equal.
            val remaining = channel.endpoints.drop(1).sortedWith(
                compareBy<CloudEndpoint> { healthByEndpoint[it.normalizedBaseUrl]?.lastLatencyMs ?: Long.MAX_VALUE }
                    .thenBy { channel.endpoints.indexOf(it) },
            )
            listOf(preferred) + remaining
        } else {
            latencyRanked
        }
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
    ): T = getText(channel, path, parameters, "application/json", MAX_METADATA_BYTES, parser)

    suspend fun <T> getHtml(
        channel: CloudChannel,
        path: String,
        parameters: Map<String, String> = emptyMap(),
        parser: (String) -> T,
    ): T = getText(channel, path, parameters, "text/html,application/xhtml+xml", MAX_HTML_BYTES, parser)

    /** Fetches a public, metadata-declared HTTPS text resource with strict host and size bounds. */
    suspend fun getExternalText(
        rawUrl: String,
        charsetName: String = "UTF-8",
        maxBytes: Long = MAX_READER_BYTES,
    ): String {
        if (rawUrl.length > 4_096) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "正文地址长度超过当前上限。",
                allowEndpointFailover = false,
            )
        }
        if (maxBytes !in 1L..MAX_READER_BYTES) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "正文下载大小上限无效。",
                allowEndpointFailover = false,
            )
        }
        val target = try {
            Url(rawUrl.trim())
        } catch (failure: Throwable) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "正文地址不是有效 URL。",
                failure,
                allowEndpointFailover = false,
            )
        }
        val host = target.host.lowercase().trimEnd('.')
        val looksLikeIpAddress = host.contains(':') || host.matches(Regex("[0-9.]+"))
        val hasCredentials = !target.user.isNullOrEmpty() || !target.password.isNullOrEmpty()
        if (target.protocol.name != "https" || target.host.isBlank() || target.port != 443 ||
            hasCredentials || target.fragment.isNotEmpty() || looksLikeIpAddress || !host.contains('.') ||
            host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".lan") || host.endsWith(".home")
        ) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "正文地址必须是公开主机上的 HTTPS 地址。",
                allowEndpointFailover = false,
            )
        }

        val response = try {
            client.get(target.toString()) { header(HttpHeaders.Accept, "text/plain,*/*") }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            throw ProviderException(
                ProviderException.Reason.UNAVAILABLE,
                "轻小说正文资源暂不可用。",
                failure,
            )
        }
        if (!response.status.isSuccess()) {
            response.bodyAsChannel().cancel()
            throw statusException(response.status)
        }

        val finalUrl = response.call.request.url
        if (finalUrl.protocol.name != "https" ||
            !finalUrl.host.equals(target.host, ignoreCase = true) || finalUrl.port != target.port
        ) {
            response.bodyAsChannel().cancel()
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "正文资源尝试跳转到未验证的站点，已拒绝。",
                allowEndpointFailover = false,
            )
        }
        return readBodyLimited(response, maxBytes, charsetName)
    }

    private suspend fun <T> getText(
        channel: CloudChannel,
        path: String,
        parameters: Map<String, String>,
        accept: String,
        maxBytes: Long,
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

                if (!response.status.isSuccess()) {
                    response.bodyAsChannel().cancel()
                    throw statusException(response.status)
                }

                // Provider-created clients disable automatic redirects. This check is a second
                // boundary against accepting a response from an unregistered origin.
                val finalUrl = response.call.request.url
                val expectedHost = Url(endpoint.normalizedBaseUrl).host
                if (finalUrl.protocol.name != "https" ||
                    !finalUrl.host.equals(expectedHost, ignoreCase = true) ||
                    finalUrl.port != Url(endpoint.normalizedBaseUrl).port
                ) {
                    response.bodyAsChannel().cancel()
                    throw ProviderException(
                        ProviderException.Reason.UNAVAILABLE,
                        "云端节点尝试跳转到未登记的站点，已拒绝该响应。",
                        allowEndpointFailover = false,
                    )
                }

                val body = readBodyLimited(response, maxBytes)
                if (body.isBlank()) {
                    throw ProviderException(ProviderException.Reason.UNAVAILABLE, "云端返回了空响应。")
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

    private suspend fun readBodyLimited(
        response: HttpResponse,
        maxBytes: Long,
        charsetName: String = "UTF-8",
    ): String {
        val channel = response.bodyAsChannel()
        try {
            val declaredLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            if (declaredLength != null && declaredLength > maxBytes) {
                throw ProviderException(
                    ProviderException.Reason.INVALID_DATA,
                    "云端响应超过当前内容大小上限。",
                    allowEndpointFailover = false,
                )
            }

            // Read at most maxBytes + 1 bytes. This detects overflow without buffering an
            // unbounded response in bodyAsText(). Decode only after the bounded read completes.
            val buffer = channel.readBuffer(maxBytes + 1L)
            if (buffer.size > maxBytes) {
                throw ProviderException(
                    ProviderException.Reason.INVALID_DATA,
                    "云端响应超过当前内容大小上限。",
                    allowEndpointFailover = false,
                )
            }
            val charset = try {
                KtorCharsets.forName(charsetName)
            } catch (failure: Throwable) {
                throw ProviderException(
                    ProviderException.Reason.INVALID_DATA,
                    "轻小说文本使用了当前平台不支持的字符编码：$charsetName。",
                    failure,
                    allowEndpointFailover = false,
                )
            }
            return buffer.readText(charset)
        } finally {
            // Cancel any unread remainder on success, overflow, parse failure, or cancellation.
            channel.cancel()
        }
    }

    private fun statusException(status: HttpStatusCode): ProviderException {
        val retryableServerError = status.value in 500..599
        val reason = when (status.value) {
            401 -> ProviderException.Reason.UNAUTHORIZED
            403 -> ProviderException.Reason.FORBIDDEN
            404 -> ProviderException.Reason.NOT_FOUND
            429 -> ProviderException.Reason.RATE_LIMITED
            408 -> ProviderException.Reason.UNAVAILABLE
            else -> if (retryableServerError) ProviderException.Reason.UNAVAILABLE else ProviderException.Reason.INVALID_DATA
        }
        return ProviderException(
            reason,
            "云端请求失败（HTTP ${status.value}）。",
            allowEndpointFailover = retryableServerError || status.value == 408,
        )
    }

    companion object {
        private const val MAX_METADATA_BYTES = 4_000_000L
        private const val MAX_HTML_BYTES = 1_500_000L
        private const val MAX_READER_BYTES = 20_000_000L
        private val FAILOVER_REASONS = setOf(
            ProviderException.Reason.UNAVAILABLE,
            ProviderException.Reason.INVALID_DATA,
        )
    }
}
