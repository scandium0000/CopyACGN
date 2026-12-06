package com.copyacgn.data.cloud

import com.copyacgn.domain.provider.ProviderException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class CloudNetworkTest {
    private val first = CloudEndpoint("https://first.test")
    private val second = CloudEndpoint("https://second.test")
    private val channel = CloudChannel("test", listOf(first, second), maxCandidates = 2)
    @Test fun endpointRejectsInsecureOrCredentialUrls() {
        assertFailsWith<IllegalArgumentException> { CloudEndpoint("http://unsafe.test") }
        assertFailsWith<IllegalArgumentException> { CloudEndpoint("https://user@host.test") }
        assertFailsWith<IllegalArgumentException> { CloudEndpoint("https://host.test/private") }
        assertEquals("https://host.test", CloudEndpoint("https://host.test/").normalizedBaseUrl)
        assertFailsWith<IllegalArgumentException> { CloudChannel("secret", listOf(first), headers = mapOf("Authorization" to "Token secret")) }
        assertFailsWith<IllegalArgumentException> { CloudChannel("cookie", listOf(first), headers = mapOf("cookie" to "session=secret")) }
    }
    @Test fun htmlRequestsUseDedicatedAcceptHeaderAndParserBoundary() = runTest {
        var accept: String? = null
        val engine = MockEngine { request ->
            accept = request.headers[HttpHeaders.Accept]
            respond("<html><body>目录</body></html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
        }
        val network = CloudNetwork(HttpClient(engine), NodeHealthTracker({ 0L })) { 0L }
        val result = network.getHtml(CloudChannel("html", listOf(first)), "/") { body ->
            assertTrue(body.contains("目录")); "parsed"
        }
        assertEquals("parsed", result)
        assertEquals("text/html,application/xhtml+xml", accept)
    }
    @Test fun malformedSuccessfulHttpResponseFailsOverAndIsNotMarkedHealthy() = runTest {
        var now = 1_000L
        val health = NodeHealthTracker({ now })
        val requestedHosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedHosts += request.url.host
            if (request.url.host == "first.test") respond("not-json", headers = jsonHeaders)
            else respond("{\"value\":42}", headers = jsonHeaders)
        }
        val network = CloudNetwork(HttpClient(engine), health) { now }
        val result = network.getJson(channel, "/data") { body ->
            if (!body.startsWith("{")) throw ProviderException(ProviderException.Reason.INVALID_DATA, "bad json")
            body
        }
        assertEquals("{\"value\":42}", result)
        assertEquals(listOf("first.test", "second.test"), requestedHosts)
        assertEquals(1, health.snapshot(first).failureCount)
        assertEquals(0, health.snapshot(second).failureCount)
        assertTrue(health.snapshot(first).cooldownUntilMs > now)
        now += 1
    }
    @Test fun rateLimitDoesNotFanOutToOtherNodes() = runTest {
        var requestCount = 0
        val engine = MockEngine { requestCount++; respond("rate limited", status = HttpStatusCode.TooManyRequests, headers = jsonHeaders) }
        val network = CloudNetwork(HttpClient(engine), NodeHealthTracker({ 0L })) { 0L }
        val error = assertFailsWith<ProviderException> { network.getJson(channel, "/data") { it } }
        assertEquals(ProviderException.Reason.RATE_LIMITED, error.reason)
        assertEquals(1, requestCount)
    }
    @Test fun businessFailureDoesNotFanOutEvenWithUnavailableReason() = runTest {
        var requestCount = 0
        val engine = MockEngine { requestCount++; respond("{\"code\":210}", headers = jsonHeaders) }
        val network = CloudNetwork(HttpClient(engine), NodeHealthTracker({ 0L })) { 0L }
        val error = assertFailsWith<ProviderException> {
            network.getJson(channel, "/data") { throw ProviderException(ProviderException.Reason.UNAVAILABLE, "Business rejection", allowEndpointFailover = false) }
        }
        assertEquals(1, requestCount); assertEquals("Business rejection", error.message)
    }
    @Test fun cooldownPrefersHealthyNodeAndLatencyOrdersFutureRequests() = runTest {
        var now = 10_000L
        val health = NodeHealthTracker({ now }, failureCooldownMs = 2_000L)
        health.markSuccess(first, 10); health.markSuccess(second, 20)
        assertEquals(first, health.orderedEndpoints(channel).first())
        health.markFailure(first); assertEquals(second, health.orderedEndpoints(channel).first())
        now += 2_001; health.markSuccess(first, 100)
        assertEquals(second, health.orderedEndpoints(channel).first())
    }
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
}
