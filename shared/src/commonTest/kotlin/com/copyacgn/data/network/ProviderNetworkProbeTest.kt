package com.copyacgn.data.network

import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.network.EndpointProfile
import com.copyacgn.domain.network.HostHealthState
import com.copyacgn.domain.network.ProviderNetworkProfile
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ProviderNetworkProbeTest {
    private fun profile() = ProviderNetworkProfile(
        providerId = ProviderId("probe-test"),
        displayName = "Probe Test",
        apiBaseUrl = "https://api.probe.test",
        allowedHosts = setOf("api.probe.test"),
        endpoints = listOf(EndpointProfile("primary", "https://api.probe.test")),
        healthPath = "/v0/subjects",
    )

    @Test
    fun onlyAValidPaginatedApiResponseIsHealthy() = runTest {
        val body = """{"total":1,"data":[{"id":1}]}"""
        val probe = ProviderNetworkProbe(
            HttpClient(MockEngine {
                respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }) { followRedirects = false; expectSuccess = false },
        ) { 100L }
        val result = probe.probe(profile()).single()
        assertEquals(HostHealthState.API_HEALTHY, result.state)
        assertEquals(200, result.httpStatus)
    }

    @Test
    fun authForbiddenRateLimitAndUnexpectedHttpAreNotHealthy() = runTest {
        val statuses = listOf(
            HttpStatusCode.Unauthorized to HostHealthState.AUTH_REQUIRED,
            HttpStatusCode.Forbidden to HostHealthState.BLOCKED_OR_FORBIDDEN,
            HttpStatusCode.NotFound to HostHealthState.HTTP_ERROR,
            HttpStatusCode.TooManyRequests to HostHealthState.RATE_LIMITED,
            HttpStatusCode.ServiceUnavailable to HostHealthState.HTTP_ERROR,
        )
        statuses.forEach { (status, expected) ->
            val probe = ProviderNetworkProbe(
                HttpClient(MockEngine { respond("{}", status = status) }) {
                    followRedirects = false
                    expectSuccess = false
                },
            ) { 100L }
            assertEquals(expected, probe.probe(profile()).single().state)
        }
    }

    @Test
    fun htmlAndMalformedJsonAreReportedAsInvalidResponses() = runTest {
        val probe = ProviderNetworkProbe(
            HttpClient(MockEngine {
                respond("<html>not an api</html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
            }) { followRedirects = false; expectSuccess = false },
        ) { 100L }
        assertEquals(HostHealthState.INVALID_RESPONSE, probe.probe(profile()).single().state)
    }

    @Test
    fun timeoutIsNotReportedAsApiHealthy() = runTest {
        val probe = ProviderNetworkProbe(
            HttpClient(MockEngine { throw IllegalStateException("connection timeout") }) {
                followRedirects = false
                expectSuccess = false
            },
        ) { 100L }
        assertEquals(HostHealthState.CONNECTION_TIMEOUT, probe.probe(profile()).single().state)
    }

    @Test
    fun oversizedProbeResponseIsAnInvalidResponseNotAReachabilityFailure() = runTest {
        val probe = ProviderNetworkProbe(
            HttpClient(MockEngine {
                respond(
                    "{}".padEnd(300_000),
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.ContentLength to listOf("300000"),
                    ),
                )
            }) { followRedirects = false; expectSuccess = false },
        ) { 100L }
        assertEquals(HostHealthState.INVALID_RESPONSE, probe.probe(profile()).single().state)
    }

    @Test
    fun dnsAndTlsFailuresHaveDistinctStates() = runTest {
        val dnsProbe = ProviderNetworkProbe(
            HttpClient(MockEngine { throw IllegalStateException("UnknownHostException: no address associated with host") }) {
                followRedirects = false
                expectSuccess = false
            },
        ) { 100L }
        assertEquals(HostHealthState.DNS_FAILURE, dnsProbe.probe(profile()).single().state)

        val tlsProbe = ProviderNetworkProbe(
            HttpClient(MockEngine { throw IllegalStateException("SSLHandshakeException: certificate verify failed") }) {
                followRedirects = false
                expectSuccess = false
            },
        ) { 100L }
        assertEquals(HostHealthState.TLS_FAILURE, tlsProbe.probe(profile()).single().state)
    }

}
