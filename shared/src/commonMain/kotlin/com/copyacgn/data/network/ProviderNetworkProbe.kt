package com.copyacgn.data.network

import com.copyacgn.domain.network.HostHealthState
import com.copyacgn.domain.network.HostProbeResult
import com.copyacgn.domain.network.ProviderNetworkProfile
import com.copyacgn.domain.network.ProviderNetworkProfileValidator
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.core.readText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Read-only probe abstraction so providers can be tested without real network access. */
fun interface HostProbe {
    suspend fun probe(profile: ProviderNetworkProfile): List<HostProbeResult>
}

/** Low-frequency, user-triggered read-only probe. It does not retry or bypass error states. */
class ProviderNetworkProbe(
    private val client: HttpClient,
    private val clock: () -> Long,
) : HostProbe {
    override suspend fun probe(profile: ProviderNetworkProfile): List<HostProbeResult> {
        val safeProfile = ProviderNetworkProfileValidator.validate(profile)
        return safeProfile.endpoints.filter { it.enabled }.sortedBy { it.priority }.map { endpoint ->
            probeOne(safeProfile, endpoint.baseUrl)
        }
    }

    private suspend fun probeOne(profile: ProviderNetworkProfile, endpoint: String): HostProbeResult {
        val started = clock()
        return try {
            val url = URLBuilder(endpoint).apply {
                encodedPathSegments = profile.healthPath.trim('/').split('/')
                parameters.append("type", "2")
                parameters.append("limit", "1")
            }.buildString()
            val response = client.get(url) {
                header(HttpHeaders.Accept, "application/json")
                header(HttpHeaders.UserAgent, "CopyACGN/0.1 (https://github.com/scandium0000/CopyACGN)")
            }
            val elapsed = (clock() - started).coerceAtLeast(0L)
            val finalUrl = response.call.request.url
            val expectedHost = Url(endpoint).host
            if (finalUrl.protocol.name != "https" ||
                !finalUrl.host.equals(expectedHost, ignoreCase = true) ||
                finalUrl.port != Url(endpoint).port
            ) {
                response.bodyAsChannel().cancel()
                return HostProbeResult(endpoint, HostHealthState.INVALID_RESPONSE, response.status.value, elapsed,
                    "重定向目标与当前 Provider 端点不一致。", clock())
            }
            if (response.status.value !in 200..299) {
                response.bodyAsChannel().cancel()
            }
            when (response.status.value) {
                401 -> HostProbeResult(endpoint, HostHealthState.AUTH_REQUIRED, 401, elapsed, "端点要求认证。", clock())
                403 -> HostProbeResult(endpoint, HostHealthState.BLOCKED_OR_FORBIDDEN, 403, elapsed, "端点拒绝访问。", clock())
                429 -> HostProbeResult(endpoint, HostHealthState.RATE_LIMITED, 429, elapsed, "端点触发限流；未自动重试。", clock())
                in 200..299 -> {
                    val body = readLimited(response)
                    val valid = runCatching {
                        val root = Json.parseToJsonElement(body).jsonObject
                        root["data"] is JsonArray && root["total"]?.jsonPrimitive?.content?.toIntOrNull() != null
                    }.getOrDefault(false)
                    if (valid) HostProbeResult(endpoint, HostHealthState.API_HEALTHY, response.status.value, elapsed,
                        "Bangumi 公开 API 返回了预期分页结构。", clock())
                    else HostProbeResult(endpoint, HostHealthState.INVALID_RESPONSE, response.status.value, elapsed,
                        "HTTP 可达，但响应不符合 Bangumi 分页结构。", clock())
                }
                else -> HostProbeResult(
                    endpoint,
                    HostHealthState.HTTP_ERROR,
                    response.status.value,
                    elapsed,
                    "HTTP ${response.status.value}；响应未被视为 API 健康。",
                    clock(),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            val message = failure.message.orEmpty()
            val normalized = (failure.toString() + " " + message).lowercase()
            val state = when {
                "response exceeds the size limit" in normalized -> HostHealthState.INVALID_RESPONSE
                "unknownhost" in normalized || "unknown host" in normalized || "dns" in normalized ||
                    "no address associated" in normalized || "failed to resolve" in normalized || "eai_noname" in normalized -> HostHealthState.DNS_FAILURE
                "timeout" in normalized || "timed out" in normalized -> HostHealthState.CONNECTION_TIMEOUT
                "ssl" in normalized || "certificate" in normalized || "certpath" in normalized || "handshake" in normalized -> HostHealthState.TLS_FAILURE
                else -> HostHealthState.UNREACHABLE
            }
            HostProbeResult(
                endpoint,
                state,
                elapsedMs = (clock() - started).coerceAtLeast(0L),
                detail = message.take(160).ifBlank { "连接失败。" },
                testedAtEpochMs = clock(),
            )
        }
    }

    private suspend fun readLimited(response: HttpResponse): String {
        val channel = response.bodyAsChannel()
        try {
            val length = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            require(length == null || length <= MAX_PROBE_BYTES) { "Probe response exceeds the size limit." }
            val buffer = channel.readBuffer(MAX_PROBE_BYTES + 1L)
            require(buffer.size <= MAX_PROBE_BYTES) { "Probe response exceeds the size limit." }
            return buffer.readText()
        } finally {
            channel.cancel()
        }
    }

    private companion object { const val MAX_PROBE_BYTES = 256_000L }
}
