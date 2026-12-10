// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider

import com.copyacgn.data.provider.yinghua.SakuraCompatibleAnimeProvider
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.SeasonId
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SakuraPlaybackIntegrationTest {
    @Test
    fun followsOnePublicPlayerFrameAndReadsItsCustomHlsConfig() = runTest {
        val episodePageUrl = "https://yinghuadongman.org.cn/v/71106-2-4"
        val episodePage = """
            <html><body><iframe id="video-player-frame" src="https://player.example/embed/71106-2-4"></iframe></body></html>
        """.trimIndent()
        val playerPage = """
            <html><body><script>
              var player = { type: 'customHls', url: 'https://v.lzcdn31.com/20261006/12387_edf6/manifest' };
            </script></body></html>
        """.trimIndent()
        val engine = MockEngine { request ->
            when (request.url.host) {
                "yinghuadongman.org.cn" -> {
                    assertEquals("/v/71106-2-4", request.url.encodedPath.trimEnd('/'))
                    respond(episodePage, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
                }
                "player.example" -> {
                    assertEquals("/embed/71106-2-4", request.url.encodedPath.trimEnd('/'))
                    assertEquals(episodePageUrl.trimEnd('/'), request.headers["Referer"]?.trimEnd('/') ?: "")
                    respond(playerPage, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
                }
                else -> error("Unexpected host: ${request.url.host}")
            }
        }
        val provider = SakuraCompatibleAnimeProvider(
            sourceId = "yinghua",
            sourceName = "樱花动漫",
            baseUrl = "https://yinghuadongman.org.cn",
            client = HttpClient(engine) { followRedirects = false },
        ) { 10_000L }

        try {
            val source = provider.resolvePlayback(
                PlaybackRequest(
                    contentId = ContentId("yinghua:anime:71106"),
                    episodeId = EpisodeId("yinghua:71106:2:4"),
                    lineId = SeasonId("yinghua:71106:2"),
                    providerPath = "/v/71106-2-4/",
                ),
            )
            assertEquals("https://v.lzcdn31.com/20261006/12387_edf6/manifest", source.uri)
            assertEquals(PlaybackProtocol.HLS, source.protocol)
            assertEquals("https://player.example/embed/71106-2-4", source.requestHeaders["Referer"])
        } finally {
            provider.close()
        }
    }
}
