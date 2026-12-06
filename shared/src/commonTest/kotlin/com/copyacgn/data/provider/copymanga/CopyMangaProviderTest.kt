package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class CopyMangaProviderTest {
    @Test fun descriptorDeclaresOnlyMangaAndLightNovelSupport() {
        val provider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected") })) { 0L }
        assertEquals(setOf(ContentType.MANGA, ContentType.LIGHT_NOVEL), provider.descriptor.supportedTypes)
        assertFalse(provider.descriptor.supports(ContentType.ANIME))
        provider.close()
    }
    @Test fun catalogSearchDetailAndStructureWorkThroughSharedContract() = runTest {
        val requestedPaths = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedPaths += request.url.encodedPath
            val body = when (request.url.encodedPath) {
                "/api/v3/comics" -> { assertEquals("-popular", request.url.parameters["ordering"]); CopyMangaFixtures.mangaPage() }
                "/api/v3/books" -> CopyMangaFixtures.novelPage()
                "/api/v3/search/comic" -> { assertEquals("索引", request.url.parameters["q"]); CopyMangaFixtures.mangaPage() }
                "/api/v3/search/books" -> CopyMangaFixtures.novelPage()
                "/api/v3/comic2/star-library" -> CopyMangaFixtures.mangaDetail
                "/api/v3/comic/star-library/group/default/chapters" -> CopyMangaFixtures.mangaChapters
                "/api/v3/book/moon-index" -> CopyMangaFixtures.novelDetail
                "/api/v3/book/moon-index/volumes" -> CopyMangaFixtures.novelVolumes
                else -> error("Unexpected test path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }
        val catalog = provider.catalog(PageRequest(limit = 2))
        assertEquals(listOf(ContentId("copymanga:manga:star-library"), ContentId("copymanga:novel:moon-index")), catalog.items.map { it.id })
        assertEquals("1:1", catalog.nextCursor)
        val search = provider.search(" 索引 ")
        assertEquals(3, search.items.size)
        assertTrue(search.items.all { it.id.value.startsWith("copymanga:") })
        val manga = provider.workDetail(ContentId("copymanga:manga:star-library"))
        val mangaStructure = assertIs<ContentStructure.Manga>(manga.structure)
        assertEquals(listOf("chapter-a", "chapter-b"), mangaStructure.chapters.map { it.id.value })
        val count = requestedPaths.size
        assertEquals(mangaStructure, provider.contentStructure(manga.summary.id))
        assertEquals(count, requestedPaths.size)
        val novel = provider.workDetail(ContentId("copymanga:novel:moon-index"))
        val novelStructure = assertIs<ContentStructure.LightNovel>(novel.structure)
        assertEquals(listOf("volume-1", "volume-2"), novelStructure.volumes.map { it.id.value })
        assertEquals(listOf("volume-volume-1", "volume-volume-2"), novelStructure.chapters.map { it.id.value })
        provider.close()
    }
    @Test fun typedRequestsAvoidUnsupportedBranches() = runTest {
        val requestedPaths = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedPaths += request.url.encodedPath
            val body = when (request.url.encodedPath) {
                "/api/v3/comics" -> CopyMangaFixtures.mangaPage()
                "/api/v3/search/books" -> CopyMangaFixtures.novelPage()
                else -> error("Unexpected test path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 0L }
        assertTrue(provider.catalog(PageRequest(type = ContentType.ANIME)).items.isEmpty())
        assertTrue(provider.search("索引", PageRequest(type = ContentType.ANIME)).items.isEmpty())
        assertTrue(requestedPaths.isEmpty())
        val manga = provider.catalog(PageRequest(limit = 1, type = ContentType.MANGA))
        assertEquals(listOf(ContentId("copymanga:manga:star-library")), manga.items.map { it.id })
        assertEquals("1:0", manga.nextCursor)
        val novels = provider.search("索引", PageRequest(type = ContentType.LIGHT_NOVEL))
        assertEquals(listOf(ContentId("copymanga:novel:moon-index")), novels.items.map { it.id })
        assertEquals(listOf("/api/v3/comics", "/api/v3/search/books"), requestedPaths)
        provider.close()
    }
    @Test fun invalidCursorAndCrossProviderIdAreRejectedWithoutRequests() = runTest {
        val provider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected") })) { 0L }
        val cursorError = assertFailsWith<ProviderException> { provider.catalog(PageRequest(cursor = "broken")) }
        assertEquals(ProviderException.Reason.INVALID_DATA, cursorError.reason)
        val idError = assertFailsWith<ProviderException> { provider.workDetail(ContentId("mock:manga:other")) }
        assertEquals(ProviderException.Reason.NOT_FOUND, idError.reason)
        provider.close()
    }
}
