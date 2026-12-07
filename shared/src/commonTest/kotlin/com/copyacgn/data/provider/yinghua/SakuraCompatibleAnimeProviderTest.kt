package com.copyacgn.data.provider.yinghua

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SakuraCompatibleAnimeProviderTest {
    @Test
    fun configuredSourceUsesItsOwnHostAndNamespacedWorkIds() = runTest {
        val hosts = mutableListOf<String>()
        val paths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            hosts += request.url.host
            val path = request.url.encodedPath.trimEnd('/').ifEmpty { "/" }
            paths += path
            val body = when (path) {
                "/" -> YinghuaFixtures.catalog
                "/u" -> YinghuaFixtures.search
                "/p/71106" -> YinghuaFixtures.detail
                else -> error("Unexpected request path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        })
        val provider = SakuraCompatibleAnimeProvider(
            client = client,
            clock = { 1_000L },
            sourceId = "age",
            sourceName = "AGE 动漫",
            baseUrl = "https://agedm.io",
        )

        try {
            val catalog = provider.catalog(PageRequest(limit = 2, type = ContentType.ANIME))
            val search = provider.search("名侦探柯南", PageRequest(limit = 2, type = ContentType.ANIME))
            val detail = provider.workDetail(ContentId("age:anime:71106"))

            assertEquals("age", provider.descriptor.id.value)
            assertEquals(false, ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
            assertEquals("age:anime:71106", catalog.items.first().id.value)
            assertEquals("age:anime:64368", search.items.single().id.value)
            assertEquals("age:anime:71106", detail.summary.id.value)

            val animeStructure = detail.structure as ContentStructure.Anime
            assertEquals("age:71106:1:1", animeStructure.episodes.first().id.value)

            assertEquals(listOf("agedm.io", "agedm.io", "agedm.io"), hosts)
            assertEquals(listOf("/", "/u", "/p/71106"), paths)
        } finally {
            provider.close()
        }
    }

    @Test
    fun sourceRejectsWorkIdsBelongingToAnotherProvider() = runTest {
        val provider = SakuraCompatibleAnimeProvider(
            client = HttpClient(MockEngine { error("No request should be made for a foreign content ID.") }),
            sourceId = "omofun",
            sourceName = "OmoFun",
            baseUrl = "https://omofun.in",
        )

        try {
            val failure = assertFailsWith<ProviderException> {
                provider.workDetail(ContentId("age:anime:71106"))
            }
            assertEquals(ProviderException.Reason.NOT_FOUND, failure.reason)
        } finally {
            provider.close()
        }
    }

    @Test
    fun sourceRequiresHttpsOriginWithoutPath() {
        assertFailsWith<IllegalArgumentException> {
            SakuraCompatibleAnimeProvider(
                sourceId = "bad-source",
                sourceName = "Invalid source",
                baseUrl = "http://example.com",
            )
        }
        assertFailsWith<IllegalArgumentException> {
            SakuraCompatibleAnimeProvider(
                sourceId = "bad-source",
                sourceName = "Invalid source",
                baseUrl = "https://example.com/not-an-origin",
            )
        }
    }
}
