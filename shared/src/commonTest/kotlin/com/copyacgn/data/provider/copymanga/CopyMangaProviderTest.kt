package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.CatalogFilter
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.domain.provider.FilterTarget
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CopyMangaProviderTest {
    @Test
    fun descriptorDeclaresOnlyMangaAndLightNovelSupport() {
        val provider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected") })) { 0L }
        assertEquals(setOf(ContentType.MANGA, ContentType.LIGHT_NOVEL), provider.descriptor.supportedTypes)
        assertFalse(provider.descriptor.supports(ContentType.ANIME))
        provider.close()
    }

    @Test
    fun catalogSearchDetailAndStructureWorkThroughSharedContract() = runTest {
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

    @Test
    fun dynamicFiltersAreLoadedAndMappedOnlyToCatalogParameters() = runTest {
        val catalogParams = mutableMapOf<String, String?>()
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v3/h5/filter/comic/tags" -> respond(
                    """{"code":200,"results":{"theme":[{"path_word":"fantasy","name":"奇幻","count":8}],"top":[{"path_word":"finish","name":"已完结"},{"path_word":"korea","name":"韩漫"}]}}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/api/v3/comics" -> {
                    catalogParams["theme"] = request.url.parameters["theme"]
                    catalogParams["top"] = request.url.parameters["top"]
                    catalogParams["ordering"] = request.url.parameters["ordering"]
                    respond(CopyMangaFixtures.mangaPage(), headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
                "/api/v3/search/comic" -> respond(CopyMangaFixtures.mangaPage(), headers = headersOf(HttpHeaders.ContentType, "application/json"))
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }
        val options = provider.filterOptions(ContentType.MANGA)
        assertEquals(setOf(FilterDimension.GENRE, FilterDimension.REGION, FilterDimension.STATUS, FilterDimension.SORT), options.groups.map { it.dimension }.toSet())
        assertEquals(setOf(FilterTarget.CATALOG), options.targets)

        provider.catalog(
            PageRequest(
                limit = 2,
                type = ContentType.MANGA,
                filters = CatalogFilter(
                    providerId = CopyMangaProvider.PROVIDER_ID,
                    contentType = ContentType.MANGA,
                    selected = mapOf(
                        FilterDimension.GENRE to setOf("fantasy"),
                        FilterDimension.STATUS to setOf("finish"),
                        FilterDimension.SORT to setOf("-datetime_updated"),
                    ),
                ),
            ),
        )
        assertEquals("fantasy", catalogParams["theme"])
        assertEquals("finish", catalogParams["top"])
        assertEquals("-datetime_updated", catalogParams["ordering"])

        val searchError = assertFailsWith<ProviderException> {
            provider.search(
                "索引",
                PageRequest(
                    type = ContentType.MANGA,
                    filters = CatalogFilter(
                        providerId = CopyMangaProvider.PROVIDER_ID,
                        contentType = ContentType.MANGA,
                        selected = mapOf(FilterDimension.GENRE to setOf("fantasy")),
                    ),
                ),
            )
        }
        assertEquals(ProviderException.Reason.UNSUPPORTED_CAPABILITY, searchError.reason)
        provider.close()
    }

    @Test
    fun oneCatalogBranchCanSucceedWhenTheOtherIsUnavailable() = runTest {
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            requested += request.url.encodedPath
            if (request.url.encodedPath == "/api/v3/comics") {
                respond(CopyMangaFixtures.mangaPage(), headers = headersOf(HttpHeaders.ContentType, "application/json"))
            } else if (request.url.encodedPath == "/api/v3/books") {
                respond("upstream unavailable", status = HttpStatusCode.ServiceUnavailable)
            } else {
                error("Unexpected path: ${request.url.encodedPath}")
            }
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }
        val page = provider.catalog(PageRequest(limit = 2))
        assertEquals(2, page.items.size)
        assertTrue(page.items.all { it.type == ContentType.MANGA })
        assertEquals("2:0", page.nextCursor, "The failed novel branch must retain its old cursor for retry.")
        assertTrue(requested.count { it == "/api/v3/books" } >= 1)
        provider.close()
    }

    @Test
    fun selectedMapiAndApiHostsDriveRealProviderRequests() = runTest {
        val requestedHosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedHosts += request.url.host
            val body = when (request.url.encodedPath) {
                "/api/v3/comics" -> CopyMangaFixtures.mangaPage()
                "/api/v3/books" -> CopyMangaFixtures.novelPage()
                else -> error("Unexpected test path: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }
        provider.bindMirrorSelection {
            CopyMangaMirrorSelection(
                mapiMirrorId = "mapi-fgjfghkkcenter",
                apiMirrorId = "api-copy2000",
            )
        }

        provider.catalog(PageRequest(limit = 2, type = ContentType.MANGA))
        provider.catalog(PageRequest(limit = 2, type = ContentType.LIGHT_NOVEL))

        assertEquals(
            listOf("mapi.fgjfghkkcenter.club", "api.copy2000.online"),
            requestedHosts,
        )
        provider.close()
    }

    @Test
    fun failedMapiChannelFallsBackToTheUserSelectedApiHost() = runTest {
        val requestedHosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedHosts += request.url.host
            if (request.url.host.startsWith("mapi.")) {
                respond("upstream unavailable", status = HttpStatusCode.ServiceUnavailable)
            } else {
                respond(CopyMangaFixtures.mangaPage(), headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }
        provider.bindMirrorSelection {
            CopyMangaMirrorSelection(
                mapiMirrorId = "mapi-fgjfghkkcenter",
                apiMirrorId = "api-copy2000",
            )
        }

        val page = provider.catalog(PageRequest(limit = 2, type = ContentType.MANGA))

        assertTrue(page.items.isNotEmpty())
        assertEquals(
            listOf(
                "mapi.fgjfghkkcenter.club",
                "mapi.hotmangasd.com",
                "mapi.hotmangasf.com",
                "api.copy2000.online",
            ),
            requestedHosts,
        )
        provider.close()
    }

    @Test
    fun typedRequestsAvoidUnsupportedBranches() = runTest {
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

    @Test
    fun mangaFilterOptionsFallBackWhenTheDedicatedEndpointIsMissing() = runTest {
        val requestedHosts = mutableListOf<String>()
        val requestedPaths = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedHosts += request.url.host
            requestedPaths += request.url.encodedPath
            when (request.url.encodedPath) {
                "/api/v3/h5/filter/comic/tags" -> respond(
                    "{}",
                    status = HttpStatusCode.NotFound,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/api/v3/theme/comic/count" -> respond(
                    """{"code":200,"message":"ok","results":{"list":[{"path_word":"fantasy","name":"奇幻","count":3}]}}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> error("Unexpected filter endpoint: ${request.url.encodedPath}")
            }
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }

        val options = provider.filterOptions(ContentType.MANGA)

        assertTrue(options.groups.any { group ->
            group.dimension == FilterDimension.GENRE && group.options.any { it.value == "fantasy" }
        })
        assertTrue(FilterTarget.CATALOG in options.targets)
        assertEquals(listOf("/api/v3/h5/filter/comic/tags", "/api/v3/theme/comic/count"), requestedPaths)
        assertTrue(requestedHosts.first().startsWith("api."))
        assertTrue(requestedHosts.last().startsWith("mapi."))
        provider.close()
    }

    @Test
    fun mangaFilterFallbackDoesNotRetryAnExhaustedApiChannel() = runTest {
        val requestedHosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedHosts += request.url.host
            respond("upstream unavailable", status = HttpStatusCode.ServiceUnavailable)
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }

        val failure = assertFailsWith<ProviderException> {
            provider.filterOptions(ContentType.MANGA)
        }

        assertEquals(ProviderException.Reason.UNAVAILABLE, failure.reason)
        assertEquals(
            listOf(
                "api.copy202601.com",
                "api.copy2000.online",
                "api.2026copy.com",
                "mapi.hotmangasd.com",
                "mapi.fgjfghkkcenter.club",
                "mapi.hotmangasf.com",
            ),
            requestedHosts,
        )
        assertEquals(6, requestedHosts.size)
        provider.close()
    }

    @Test
    fun oneMangaRequestNeverAttemptsMoreThanThreeHostsPerChannel() = runTest {
        val requestedHosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedHosts += request.url.host
            respond("upstream unavailable", status = HttpStatusCode.ServiceUnavailable)
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }

        val failure = assertFailsWith<ProviderException> {
            provider.catalog(PageRequest(limit = 1, type = ContentType.MANGA))
        }

        assertEquals(ProviderException.Reason.UNAVAILABLE, failure.reason)
        assertEquals(
            listOf(
                "mapi.hotmangasd.com",
                "mapi.fgjfghkkcenter.club",
                "mapi.hotmangasf.com",
                "api.copy202601.com",
                "api.copy2000.online",
                "api.2026copy.com",
            ),
            requestedHosts,
        )
        assertEquals(6, requestedHosts.size)
        provider.close()
    }

    @Test
    fun invalidCursorAndCrossProviderIdAreRejectedWithoutRequests() = runTest {
        val provider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected") })) { 0L }
        val cursorError = assertFailsWith<ProviderException> { provider.catalog(PageRequest(cursor = "broken")) }
        assertEquals(ProviderException.Reason.INVALID_DATA, cursorError.reason)
        val idError = assertFailsWith<ProviderException> { provider.workDetail(ContentId("mock:manga:other")) }
        assertEquals(ProviderException.Reason.NOT_FOUND, idError.reason)
        provider.close()
    }
}
