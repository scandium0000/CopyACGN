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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YinghuaProviderTest {
    @Test
    fun catalogSearchAndDetailUseOnlyPublicHtmlMetadata() = runTest {
        var now = 0L
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += request.url.encodedPath.trimEnd('/').ifEmpty { "/" }
            assertEquals("yinghuadongman.org.cn", request.url.host)
            assertEquals("text/html,application/xhtml+xml", request.headers[HttpHeaders.Accept])
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[HttpHeaders.Cookie])
            val body = when (request.url.encodedPath.trimEnd('/').ifEmpty { "/" }) {
                "/" -> YinghuaFixtures.catalog
                "/u" -> if (request.url.parameters["wd"] == "无结果") {
                    YinghuaFixtures.emptySearch
                } else {
                    assertEquals("柯南", request.url.parameters["wd"])
                    YinghuaFixtures.search
                }
                "/p/71106" -> YinghuaFixtures.detail
                else -> error("Unexpected test path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        }
        val provider = YinghuaProvider(HttpClient(engine)) { now += 1_000L; now }

        assertEquals(setOf(ContentType.ANIME), provider.descriptor.supportedTypes)
        assertFalse(ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
        val first = provider.catalog(PageRequest(limit = 2))
        assertEquals(listOf("yinghua:anime:71106", "yinghua:anime:64368"), first.items.map { it.id.value })
        assertEquals("2", first.nextCursor)
        val second = provider.catalog(PageRequest(limit = 2, cursor = first.nextCursor))
        assertEquals(listOf("yinghua:anime:70000"), second.items.map { it.id.value })
        assertNull(second.nextCursor)

        val search = provider.search(" 柯南 ", PageRequest(type = ContentType.ANIME))
        assertEquals(listOf("yinghua:anime:64368"), search.items.map { it.id.value })
        assertTrue(provider.search("无结果").items.isEmpty())

        val detail = provider.workDetail(ContentId("yinghua:anime:71106"))
        assertEquals("诡异降临：我成了移动庇护所", detail.summary.title)
        val structure = assertIs<ContentStructure.Anime>(detail.structure)
        assertEquals(listOf(1, 2), structure.seasons.map { it.number })
        assertEquals(listOf("yinghua:71106:1:1", "yinghua:71106:1:2", "yinghua:71106:2:1"), structure.episodes.map { it.id.value })
        assertEquals(structure, provider.contentStructure(detail.summary.id))
        assertEquals(listOf("/", "/", "/u", "/u", "/p/71106", "/p/71106"), requests)
        provider.close()
    }

    @Test
    fun unsupportedTypesBlankSearchAndInvalidInputsDoNotReachTheSite() = runTest {
        var requestCount = 0
        val provider = YinghuaProvider(HttpClient(MockEngine { requestCount++; error("No request expected") })) { 0L }
        assertTrue(provider.catalog(PageRequest(type = ContentType.MANGA)).items.isEmpty())
        assertTrue(provider.search("柯南", PageRequest(type = ContentType.LIGHT_NOVEL)).items.isEmpty())
        assertTrue(provider.search("   ").items.isEmpty())
        val cursorError = assertFailsWith<ProviderException> { provider.catalog(PageRequest(cursor = "broken")) }
        assertEquals(ProviderException.Reason.INVALID_DATA, cursorError.reason)
        val idError = assertFailsWith<ProviderException> { provider.workDetail(ContentId("copymanga:manga:other")) }
        assertEquals(ProviderException.Reason.NOT_FOUND, idError.reason)
        assertEquals(0, requestCount)
        provider.close()
    }
}
