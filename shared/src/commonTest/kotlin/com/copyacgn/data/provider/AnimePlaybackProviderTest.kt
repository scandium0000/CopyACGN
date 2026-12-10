// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider

import com.copyacgn.data.provider.age.AgeProvider
import com.copyacgn.data.provider.omofun.OmoFunProvider
import com.copyacgn.data.provider.yinghua.SakuraCompatibleAnimeProvider
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.SeasonId
import com.copyacgn.domain.provider.ProviderCapability
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnimePlaybackProviderTest {
    @Test
    fun ageAcceptsOnlyTheDirectHttpsUrlFromItsSelectedPlaylistEntry() = runTest {
        val payload = """{"video":{"id":20260286,"name":"AGE","playlists":{"bfzym3u8":[["第01集","https://cdn.example/one.m3u8"],["第02集","https://cdn.example/two.m3u8"]],"ffm3u8":[["第1集","https://cdn.example/alternate.mpd"]]}}}"""
        val engine = MockEngine { request ->
            assertEquals("/v2/detail/20260286", request.url.encodedPath)
            respond(payload, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val provider = AgeProvider(HttpClient(engine)) { 10_000L }

        try {
            assertTrue(ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
            val source = provider.resolvePlayback(
                PlaybackRequest(
                    ContentId("age:anime:20260286"),
                    EpisodeId("age:20260286:2:1"),
                    SeasonId("age:20260286:2"),
                ),
            )
            assertEquals("https://cdn.example/alternate.mpd", source.uri)
            assertEquals(PlaybackProtocol.DASH, source.protocol)
        } finally {
            provider.close()
        }
    }

    @Test
    fun omofunResolvesOnlyMediaDeclaredByTheEpisodeHtml5VideoElement() = runTest {
        val html = """<html><body><video><source src="https://cdn.example/episode.mpd" type="application/dash+xml"></video></body></html>"""
        val engine = MockEngine { request ->
            assertEquals("/vod/play/12345/2/1.html", request.url.encodedPath)
            respond(html, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        }
        val provider = OmoFunProvider(HttpClient(engine)) { 10_000L }

        try {
            assertTrue(ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
            val source = provider.resolvePlayback(
                PlaybackRequest(
                    ContentId("omofun:anime:12345"),
                    EpisodeId("omofun:12345:2:1"),
                    SeasonId("omofun:12345:2"),
                ),
            )
            assertEquals("https://cdn.example/episode.mpd", source.uri)
            assertEquals(PlaybackProtocol.DASH, source.protocol)
        } finally {
            provider.close()
        }
    }

    @Test
    fun sakuraResolvesOnlyMediaDeclaredByTheEpisodeHtml5VideoElement() = runTest {
        val html = """<html><body><video src="https://cdn.example/episode.mp4"></video></body></html>"""
        val engine = MockEngine { request ->
            assertEquals("/v/71106-2-4", request.url.encodedPath)
            respond(html, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        }
        val provider = SakuraCompatibleAnimeProvider(
            sourceId = "yinghua",
            sourceName = "樱花动漫",
            baseUrl = "https://yinghuadongman.org.cn",
            client = HttpClient(engine),
        ) { 10_000L }

        try {
            assertTrue(ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
            val source = provider.resolvePlayback(
                PlaybackRequest(
                    ContentId("yinghua:anime:71106"),
                    EpisodeId("yinghua:71106:2:4"),
                    SeasonId("yinghua:71106:2"),
                    providerPath = "/v/71106-2-4/",
                ),
            )
            assertEquals("https://cdn.example/episode.mp4", source.uri)
            assertEquals(PlaybackProtocol.PROGRESSIVE, source.protocol)
        } finally {
            provider.close()
        }
    }
}
