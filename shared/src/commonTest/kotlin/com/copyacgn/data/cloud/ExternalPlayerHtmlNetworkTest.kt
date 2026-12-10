// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.cloud

import com.copyacgn.domain.provider.ProviderException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ExternalPlayerHtmlNetworkTest {
    @Test
    fun externalHtmlSendsRefererAndReturnsBoundedPublicResponse() = runTest {
        var receivedReferer: String? = null
        val engine = MockEngine { request ->
            receivedReferer = request.headers["Referer"]
            respond("<html><body>public player</body></html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
        }
        val network = CloudNetwork(HttpClient(engine) { followRedirects = false }, NodeHealthTracker({ 0L })) { 0L }
        val result = network.getExternalHtml(
            "https://player.example/embed/1",
            "https://yinghuadongman.org.cn/v/1-1-1",
        ) { html -> html }
        assertEquals("<html><body>public player</body></html>", result)
        assertEquals("https://yinghuadongman.org.cn/v/1-1-1", receivedReferer)
    }

    @Test
    fun externalHtmlFollowsABoundedHttpsRedirectToAnotherPublicHost() = runTest {
        val hosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            hosts += request.url.host
            if (request.url.host == "player.example") {
                respond(
                    "redirect",
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://player-cdn.example/frame.html"),
                )
            } else {
                respond("<html>player frame</html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
            }
        }
        val network = CloudNetwork(HttpClient(engine) { followRedirects = false }, NodeHealthTracker({ 0L })) { 0L }
        val body = network.getExternalHtml(
            "https://player.example/start",
            "https://yinghuadongman.org.cn/v/1-1-1",
        ) { it }
        assertEquals("<html>player frame</html>", body)
        assertEquals(listOf("player.example", "player-cdn.example"), hosts)
    }

    @Test
    fun externalHtmlRejectsPrivateOrInsecurePlayerPageBeforeRequest() = runTest {
        var requestCount = 0
        val network = CloudNetwork(HttpClient(MockEngine { requestCount++; respond("unused") }) { followRedirects = false }, NodeHealthTracker({ 0L })) { 0L }
        assertFailsWith<ProviderException> {
            network.getExternalHtml("http://player.example/embed", "https://yinghuadongman.org.cn/v/1-1-1") { it }
        }
        assertFailsWith<ProviderException> {
            network.getExternalHtml("https://127.0.0.1/embed", "https://yinghuadongman.org.cn/v/1-1-1") { it }
        }
        assertEquals(0, requestCount)
    }
}
