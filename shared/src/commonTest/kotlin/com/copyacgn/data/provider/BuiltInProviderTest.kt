package com.copyacgn.data.provider

import com.copyacgn.data.provider.copymanga.CopyMangaFixtures
import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.data.provider.yinghua.YinghuaFixtures
import com.copyacgn.data.provider.yinghua.YinghuaProvider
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuiltInProviderTest {
    @Test
    fun catalogKeepsSuccessfulBranchWhenOtherBranchFails() = runTest {
        val copyEngine = MockEngine { request ->
            val body = when (request.url.encodedPath) {
                "/api/v3/comics" -> CopyMangaFixtures.mangaPage()
                "/api/v3/books" -> CopyMangaFixtures.novelPage()
                else -> error("Unexpected CopyManga test path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val animeEngine = MockEngine { error("Simulated anime source outage") }
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(copyEngine)) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(animeEngine)) { 1_000L },
        )

        val page = provider.catalog(PageRequest(limit = 2))

        assertTrue(page.items.isNotEmpty())
        assertTrue(page.items.none { it.type == ContentType.ANIME })
        assertNotNull(page.nextCursor)
        assertTrue(page.nextCursor!!.contains("a="))
        provider.close()
    }

    @Test
    fun combinedCatalogInterleavesBranchesAndFinishesAnimeAfterOnePage() = runTest {
        val copyRequests = mutableListOf<String>()
        val animeRequests = mutableListOf<String>()
        val provider = provider(copyRequests, animeRequests)

        // Yinghua exposes no verified server-side pagination, so only its first page
        // participates in the combined catalog; the cursor marks the anime branch done.
        val first = provider.catalog(PageRequest(limit = 3))
        assertEquals(
            listOf("copymanga:manga:star-library", "yinghua:anime:71106", "copymanga:novel:moon-index"),
            first.items.map { it.id.value },
        )
        assertNotNull(first.nextCursor)
        assertTrue(first.nextCursor!!.contains("a=-"))

        // Second page: the anime branch is done, only CopyManga resumes its cursor.
        val second = provider.catalog(PageRequest(limit = 3, cursor = first.nextCursor))
        assertEquals(listOf("copymanga:manga:second-comic"), second.items.map { it.id.value })
        assertNull(second.nextCursor)

        assertEquals(4, (first.items + second.items).distinctBy { it.id }.size)
        assertTrue(copyRequests.all { it.startsWith("/api/") })
        assertEquals(listOf("/"), animeRequests)
        provider.close()
    }

    @Test
    fun typedSearchRoutesOnlyToTheMatchingBranch() = runTest {
        val copyRequests = mutableListOf<String>()
        val animeRequests = mutableListOf<String>()
        val provider = provider(copyRequests, animeRequests)

        val anime = provider.search("柯南", PageRequest(type = ContentType.ANIME))
        assertEquals(listOf("yinghua:anime:64368"), anime.items.map { it.id.value })
        assertTrue(copyRequests.isEmpty())
        assertEquals(listOf("/u", "/"), animeRequests) // Anime search also warms the local fuzzy-search catalog.

        val manga = provider.search("索引", PageRequest(limit = 1, type = ContentType.MANGA))
        assertEquals(listOf("copymanga:manga:star-library"), manga.items.map { it.id.value })
        assertEquals("copy:1:0", manga.nextCursor)
        assertEquals(listOf("/api/v3/search/comic"), copyRequests)
        // The earlier anime search warmed the local catalog; manga search must not
        // erase or repeat that request, so the recorded anime paths remain unchanged.
        assertEquals(listOf("/u", "/"), animeRequests)

        val unsupportedByCopy = provider.catalog(PageRequest(type = ContentType.ANIME))
        assertEquals(3, unsupportedByCopy.items.size)
        assertEquals(listOf("/u", "/", "/"), animeRequests)
        assertEquals(listOf("/api/v3/search/comic"), copyRequests)
        provider.close()
    }

    @Test
    fun detailRoutesByStableIdAndRejectsUnknownProviders() = runTest {
        val copyRequests = mutableListOf<String>()
        val animeRequests = mutableListOf<String>()
        val provider = provider(copyRequests, animeRequests)

        val anime = provider.workDetail(ContentId("yinghua:anime:71106"))
        assertIs<ContentStructure.Anime>(anime.structure)
        assertEquals(listOf("/p/71106"), animeRequests)
        val manga = provider.workDetail(ContentId("copymanga:manga:star-library"))
        assertIs<ContentStructure.Manga>(manga.structure)
        assertTrue("/api/v3/comic2/star-library" in copyRequests)
        val error = assertFailsWith<ProviderException> { provider.workDetail(ContentId("mock:anime:other")) }
        assertEquals(ProviderException.Reason.NOT_FOUND, error.reason)
        provider.close()
    }

    @Test
    fun descriptorHasNoPlaybackAndMalformedCursorsFailWithoutRequests() = runTest {
        val copyRequests = mutableListOf<String>()
        val animeRequests = mutableListOf<String>()
        val provider = provider(copyRequests, animeRequests)
        assertEquals(ContentType.entries.toSet(), provider.descriptor.supportedTypes)
        assertTrue(ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
        assertFailsWith<ProviderException> { provider.catalog(PageRequest(cursor = "broken")) }
        assertFailsWith<ProviderException> { provider.search("柯南", PageRequest(cursor = "copy:0", type = ContentType.ANIME)) }
        assertTrue(copyRequests.isEmpty())
        assertTrue(animeRequests.isEmpty())
        provider.close()
    }

    private fun provider(copyRequests: MutableList<String>, animeRequests: MutableList<String>): BuiltInProvider {
        val copyEngine = MockEngine { request ->
            copyRequests += request.url.encodedPath
            val body = when (request.url.encodedPath) {
                "/api/v3/comics" -> if (request.url.parameters["offset"] == "1") {
                    """{"code":200,"message":"ok","results":{"total":2,"list":[{"path_word":"second-comic","name":"第二部作品","cover":"http://insecure.test/cover.jpg","author":[]}]}}"""
                } else CopyMangaFixtures.mangaPage()
                "/api/v3/books" -> if (request.url.parameters["offset"] == "1") {
                    """{"code":200,"message":"ok","results":{"total":1,"list":[]}}"""
                } else CopyMangaFixtures.novelPage()
                "/api/v3/search/comic" -> CopyMangaFixtures.mangaPage()
                "/api/v3/search/books" -> CopyMangaFixtures.novelPage()
                "/api/v3/comic2/star-library" -> CopyMangaFixtures.mangaDetail
                "/api/v3/comic/star-library/group/default/chapters" -> CopyMangaFixtures.mangaChapters
                else -> error("Unexpected CopyManga test path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val animeEngine = MockEngine { request ->
            animeRequests += request.url.encodedPath.trimEnd('/').ifEmpty { "/" }
            val body = when (request.url.encodedPath.trimEnd('/').ifEmpty { "/" }) {
                "/" -> YinghuaFixtures.catalog
                "/u" -> YinghuaFixtures.search
                "/p/71106" -> YinghuaFixtures.detail
                else -> error("Unexpected Yinghua test path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        }
        var copyNow = 0L
        var animeNow = 0L
        return BuiltInProvider(
            CopyMangaProvider(HttpClient(copyEngine)) { copyNow += 1_000L; copyNow },
            YinghuaProvider(HttpClient(animeEngine)) { animeNow += 1_000L; animeNow },
        )
    }
}
