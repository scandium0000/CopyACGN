package com.copyacgn.data.provider.bangumi

import com.copyacgn.data.repository.InMemoryProviderNetworkSettingsRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.network.EndpointProfile
import com.copyacgn.domain.provider.CatalogFilter
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BangumiProviderTest {
    private val pageBody = """{
      "total":21,"limit":20,"offset":0,"data":[
        {"id":123,"type":2,"name":"Example Anime","name_cn":"示例动画","nsfw":false,
         "images":{"large":"https://lain.bgm.tv/pic/cover/l/ab/cd/123.jpg"},
         "date":"2024-04-01","platform":"TV","rating":{"score":8.5,"rank":123},
         "tags":[{"name":"奇幻","count":120}],"meta_tags":["原创"]}
      ]
    }"""

    @Test
    fun catalogSearchAndDetailUsePublicMetadataContracts() = runTest {
        val paths = mutableListOf<String>()
        var methodSeen: HttpMethod? = null
        val engine = MockEngine { request ->
            assertEquals("api.bgm.tv", request.url.host)
            assertEquals(BangumiProvider.USER_AGENT, request.headers[HttpHeaders.UserAgent])
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[HttpHeaders.Cookie])
            paths += request.url.encodedPath
            methodSeen = request.method
            when (request.url.encodedPath) {
                "/v0/subjects" -> {
                    if (request.url.parameters["limit"] == "100") respond(pageBody, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                    else {
                        assertEquals("2", request.url.parameters["type"])
                        respond(pageBody, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                }
                "/v0/search/subjects" -> {
                    assertEquals("2", request.url.parameters["limit"])
                    respond(pageBody, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
                "/v0/subjects/123" -> respond(
                    """{"id":123,"type":2,"name":"Example Anime","name_cn":"示例动画","summary":"简介。","date":"2024-04-01","platform":"TV","rating":{"score":8.5,"rank":123},"nsfw":false,"images":{"common":"https://lain.bgm.tv/pic/cover/c/123.jpg"},"meta_tags":["原创"],"tags":[{"name":"奇幻","count":120}]}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/v0/subjects/123/persons" -> respond(
                    """[{"id":456,"name":"Example Studio","type":2,"career":["producer"],"relation":"动画制作","eps":""}]""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> error("Unexpected Bangumi path: ${request.url.encodedPath}")
            }
        }
        val settings = InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile()))
        val provider = BangumiProvider(settings, HttpClient(engine)) { 10_000L }

        assertEquals(setOf(ContentType.ANIME), provider.descriptor.supportedTypes)
        assertFalse(ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
        val catalog = provider.catalog(PageRequest(limit = 2))
        assertEquals("示例动画", catalog.items.single().title)
        assertEquals("2024-04-01", catalog.items.single().releaseDate)
        assertEquals("TV", catalog.items.single().platform)
        assertEquals(8.5, catalog.items.single().score)
        assertEquals(123, catalog.items.single().rank)
        assertEquals("1", catalog.nextCursor)
        assertEquals(catalog, provider.catalog(PageRequest(limit = 2)), "Catalog pages should be served from the short-lived cache.")

        val options = provider.filterOptions(ContentType.ANIME)
        assertTrue(options.groups.any { it.dimension == FilterDimension.GENRE && it.options.any { option -> option.value == "奇幻" } })
        assertTrue(options.groups.any { it.dimension == FilterDimension.META_TAG && it.options.any { option -> option.value == "原创" } })
        assertTrue(options.groups.any { it.dimension == FilterDimension.SORT })

        val search = provider.search(
            " 示例 ",
            PageRequest(
                limit = 2,
                type = ContentType.ANIME,
                filters = CatalogFilter(
                    providerId = BangumiProvider.PROVIDER_ID,
                    contentType = ContentType.ANIME,
                    selected = mapOf(
                        FilterDimension.GENRE to setOf("奇幻"),
                        FilterDimension.META_TAG to setOf("原创"),
                        FilterDimension.SORT to setOf("rank"),
                    ),
                ),
            ),
        )
        assertEquals("示例动画", search.items.single().title)
        assertEquals(HttpMethod.Post, methodSeen)

        val detail = provider.workDetail(ContentId("bangumi:anime:123"))
        assertEquals("简介。", detail.description)
        assertEquals(listOf("原创", "奇幻"), detail.tags)
        assertEquals("2024-04-01", detail.summary.releaseDate)
        assertEquals("TV", detail.summary.platform)
        assertEquals(8.5, detail.summary.score)
        assertEquals(123, detail.summary.rank)
        assertEquals("Example Studio", detail.credits.single().name)
        assertEquals("动画制作", detail.credits.single().relation)
        assertEquals(listOf("producer"), detail.credits.single().careers)
        assertEquals(detail, provider.workDetail(ContentId("bangumi:anime:123")), "Subject details should be served from the detail cache.")
        assertEquals(listOf("/v0/subjects", "/v0/subjects", "/v0/search/subjects", "/v0/subjects/123", "/v0/subjects/123/persons"), paths)
        provider.close()
    }

    @Test
    fun wrongProviderFilterAndNonAnimeSubjectsAreRejected() = runTest {
        val provider = BangumiProvider(
            InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile())),
            HttpClient(MockEngine { error("No request expected") }),
        ) { 0L }
        val mismatch = assertFailsWith<ProviderException> {
            provider.search("x", PageRequest(filters = CatalogFilter(providerId = com.copyacgn.domain.model.ProviderId("other"))))
        }
        assertEquals(ProviderException.Reason.INVALID_DATA, mismatch.reason)
        val nonAnime = assertFailsWith<ProviderException> {
            provider.workDetail(ContentId("bangumi:anime:invalid"))
        }
        assertEquals(ProviderException.Reason.NOT_FOUND, nonAnime.reason)
        val wrongSearchType = assertFailsWith<ProviderException> {
            provider.search("x", PageRequest(type = ContentType.MANGA))
        }
        assertEquals(ProviderException.Reason.UNSUPPORTED_CAPABILITY, wrongSearchType.reason)
        val unsupportedCatalogFilter = assertFailsWith<ProviderException> {
            provider.catalog(
                PageRequest(
                    filters = CatalogFilter(
                        providerId = BangumiProvider.PROVIDER_ID,
                        contentType = ContentType.ANIME,
                        selected = mapOf(FilterDimension.GENRE to setOf("fantasy")),
                    ),
                ),
            )
        }
        assertEquals(ProviderException.Reason.UNSUPPORTED_CAPABILITY, unsupportedCatalogFilter.reason)
        provider.close()
    }

    @Test
    fun rateLimitIsNotTreatedAsFailoverOrSuccess() = runTest {
        val provider = BangumiProvider(
            InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile())),
            HttpClient(MockEngine {
                respond("{}", status = HttpStatusCode.TooManyRequests, headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }),
        ) { 0L }
        val error = assertFailsWith<ProviderException> { provider.catalog() }
        assertEquals(ProviderException.Reason.RATE_LIMITED, error.reason)
        assertFalse(error.allowEndpointFailover)
        provider.close()
    }

    @Test
    fun explicitNsfwSubjectsAreHiddenFromTheDefaultCatalogParser() {
        val page = BangumiJsonParser.parsePage(
            """{"total":2,"offset":0,"data":[
                {"id":1,"type":2,"name":"Safe title","nsfw":false},
                {"id":2,"type":2,"name":"Hidden title","nsfw":true}
            ]}""",
        )
        assertEquals(listOf("bangumi:anime:1"), page.items.map { it.id.value })
    }


    @Test
    fun unauthorizedForbiddenAndNotFoundAreNotRetriedAsHealthyOrFailoverCandidates() = runTest {
        val cases = listOf(
            HttpStatusCode.Unauthorized to ProviderException.Reason.UNAUTHORIZED,
            HttpStatusCode.Forbidden to ProviderException.Reason.FORBIDDEN,
            HttpStatusCode.NotFound to ProviderException.Reason.NOT_FOUND,
            HttpStatusCode.BadRequest to ProviderException.Reason.INVALID_DATA,
        )
        cases.forEach { (status, reason) ->
            val provider = BangumiProvider(
                InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile())),
                HttpClient(MockEngine { respond("{}", status = status) }),
            ) { 0L }
            val error = assertFailsWith<ProviderException> { provider.catalog() }
            assertEquals(reason, error.reason)
            assertFalse(error.allowEndpointFailover)
            provider.close()
        }
    }

    @Test
    fun invalidJsonIsReportedAsInvalidDataAndTimeoutAsUnavailable() = runTest {
        val invalidProvider = BangumiProvider(
            InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile())),
            HttpClient(MockEngine { respond("not-json", headers = headersOf(HttpHeaders.ContentType, "application/json")) }),
        ) { 0L }
        val invalid = assertFailsWith<ProviderException> { invalidProvider.catalog() }
        assertEquals(ProviderException.Reason.INVALID_DATA, invalid.reason)
        invalidProvider.close()

        val timeoutProvider = BangumiProvider(
            InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile())),
            HttpClient(MockEngine { throw IllegalStateException("Request timeout") }),
        ) { 0L }
        val timeout = assertFailsWith<ProviderException> { timeoutProvider.catalog() }
        assertEquals(ProviderException.Reason.UNAVAILABLE, timeout.reason)
        timeoutProvider.close()
    }

    @Test
    fun emptyBangumiPageHasNoNextCursor() {
        val page = BangumiJsonParser.parsePage("""{"total":0,"offset":0,"data":[]}""")
        assertTrue(page.items.isEmpty())
        assertNull(page.nextCursor)
    }


    @Test
    fun hiddenOnlyPageStillAdvancesSourcePagination() {
        val page = BangumiJsonParser.parsePage(
            """{"total":3,"offset":0,"data":[{"id":1,"type":2,"name":"Hidden A","nsfw":true},{"id":2,"type":2,"name":"Hidden B","nsfw":true}]}""",
        )
        assertTrue(page.items.isEmpty())
        assertEquals("2", page.nextCursor)
    }

    @Test
    fun userTagsAndMetaTagsRemainSeparateFilterKinds() {
        val parsed = BangumiJsonParser.parseTagOptions(
            """{"data":[{"nsfw":false,"tags":[{"name":"奇幻","count":8}],"meta_tags":["原创"]}]}""",
        )
        assertEquals(setOf("奇幻"), parsed.tags.keys)
        assertEquals(setOf("原创"), parsed.metaTags)
    }

    @Test
    fun missingNsfwFlagIsHiddenUntilTheProviderConfirmsItIsSafe() {
        val page = BangumiJsonParser.parsePage(
            """{"total":2,"offset":0,"data":[
                {"id":1,"type":2,"name":"Safe title","nsfw":false},
                {"id":2,"type":2,"name":"Unknown safety","summary":"flag omitted"}
            ]}""",
        )
        assertEquals(listOf("bangumi:anime:1"), page.items.map { it.id.value })

        val hidden = assertFailsWith<ProviderException> {
            BangumiJsonParser.parseDetail(
                """{"id":2,"type":2,"name":"Unknown safety","summary":"flag omitted"}""",
                "2",
            )
        }
        assertEquals(ProviderException.Reason.NOT_FOUND, hidden.reason)

        val options = BangumiJsonParser.parseTagOptions(
            """{"data":[
                {"nsfw":false,"tags":[{"name":"visible","count":1}],"meta_tags":["visible-meta"]},
                {"tags":[{"name":"unknown","count":99}],"meta_tags":["unknown-meta"]}
            ]}""",
        )
        assertEquals(setOf("visible"), options.tags.keys)
        assertEquals(setOf("visible-meta"), options.metaTags)
    }

}
