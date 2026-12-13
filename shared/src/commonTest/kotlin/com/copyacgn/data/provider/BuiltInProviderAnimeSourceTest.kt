package com.copyacgn.data.provider

import com.copyacgn.data.provider.anime.AnimeSourceCatalog
import com.copyacgn.data.provider.bangumi.BangumiProvider
import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.data.provider.copymanga.CopyMangaFixtures
import com.copyacgn.data.provider.yinghua.YinghuaProvider
import com.copyacgn.data.repository.InMemoryProviderNetworkSettingsRepository
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.PageRequest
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

class BuiltInProviderAnimeSourceTest {
    @Test
    fun selectedBangumiAdapterReceivesCatalogAndSearchRequests() = runTest {
        val requestedHosts = mutableListOf<String>()
        val requestedPaths = mutableListOf<String>()
        val bangumiClient = HttpClient(MockEngine { request ->
            requestedHosts += request.url.host
            requestedPaths += request.url.encodedPath
            respond(
                """{"data":[{"id":42,"type":2,"nsfw":false,"name":"Demo","name_cn":"测试动画"}],"total":1,"offset":0}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        val bangumiProvider = BangumiProvider(
            settingsRepository = InMemoryProviderNetworkSettingsRepository(
                listOf(BangumiProvider.defaultProfile()),
            ),
            client = bangumiClient,
            clock = { 1_000L },
        )
        val copyProvider = CopyMangaProvider(
            HttpClient(MockEngine { error("Anime routing must not call CopyManga.") }),
        ) { 1_000L }
        val yinghuaProvider = YinghuaProvider(
            HttpClient(MockEngine { error("The selected Bangumi adapter should receive this request.") }),
        ) { 1_000L }
        val builtInProvider = BuiltInProvider(
            copyProvider = copyProvider,
            animeProvider = yinghuaProvider,
            bangumiProvider = bangumiProvider,
        )

        try {
            builtInProvider.animeSourceSettings.selectSource(AnimeSourceCatalog.BANGUMI_ID)
            val page = builtInProvider.catalog(
                PageRequest(limit = 1, type = ContentType.ANIME),
            )
            val search = builtInProvider.search(
                "测试",
                PageRequest(limit = 1, type = ContentType.ANIME),
            )

            assertEquals(listOf("api.bgm.tv", "api.bgm.tv"), requestedHosts)
            assertEquals(listOf("/v0/subjects", "/v0/search/subjects"), requestedPaths)
            assertEquals("bangumi:anime:42", page.items.single().id.value)
            assertEquals("bangumi:anime:42", search.items.single().id.value)
        } finally {
            builtInProvider.close()
            bangumiProvider.close()
        }
    }

    @Test
    fun successfulEmptyAnimeSearchFallsBackToBoundedLocalFuzzyCatalogMatch() = runTest {
        val requestedPaths = mutableListOf<String>()
        val yinghuaClient = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath.trimEnd('/').ifEmpty { "/" }
            requestedPaths += path
            val body = when (path) {
                "/u" -> "<html><body><div class=search-null>很抱歉，未找到您搜索的内容</div></body></html>"
                "/" -> """<!doctype html><html><body>
                    <article class="u-movie"><a href="/p/12345/" title="海贼王"><h2>海贼王</h2></a></article>
                    <article class="u-movie"><a href="/p/54321/" title="天气之子"><h2>天气之子</h2></a></article>
                </body></html>"""
                else -> error("Unexpected Sakura request: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        })
        val copyProvider = CopyMangaProvider(
            HttpClient(MockEngine { error("Anime local fallback must not call CopyManga.") }),
        ) { 1_000L }
        val yinghuaProvider = YinghuaProvider(yinghuaClient) { 1_000L }
        val builtInProvider = BuiltInProvider(
            copyProvider = copyProvider,
            animeProvider = yinghuaProvider,
            additionalAnimeProviders = emptyMap(),
        )

        try {
            val result = builtInProvider.search("海贼玉", PageRequest(limit = 20, type = ContentType.ANIME))

            assertEquals(listOf("/u", "/"), requestedPaths)
            assertEquals(listOf("yinghua:anime:12345"), result.items.map { it.id.value })
            assertEquals(null, result.nextCursor, "Local fallback must not fabricate an upstream paging cursor.")
        } finally {
            builtInProvider.close()
        }
    }

    @Test
    fun localFuzzyMatchesAreMergedWithRemoteAnimeResults() = runTest {
        val requestedPaths = mutableListOf<String>()
        val catalogHtml = """<!doctype html><html><body>
            <article class="u-movie"><a href="/p/12345/" title="海贼王"><h2>海贼王</h2></a></article>
            <article class="u-movie"><a href="/p/54321/" title="天气之子"><h2>天气之子</h2></a></article>
        </body></html>"""
        val searchHtml = """<!doctype html><html><body>
            <article class="u-movie"><a href="/p/99999/" title="海贼玉"><h2>海贼玉</h2></a></article>
        </body></html>"""
        val yinghuaClient = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath.trimEnd('/').ifEmpty { "/" }
            requestedPaths += path
            val body = when (path) {
                "/u" -> searchHtml
                "/" -> catalogHtml
                else -> error("Unexpected Sakura request: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        })
        val builtInProvider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No manga request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(yinghuaClient) { 1_000L },
            additionalAnimeProviders = emptyMap(),
        )

        try {
            val result = builtInProvider.search("海贼王", PageRequest(limit = 20, type = ContentType.ANIME))

            assertEquals(listOf("/u", "/"), requestedPaths)
            assertEquals(
                listOf("yinghua:anime:99999", "yinghua:anime:12345"),
                result.items.map { it.id.value },
            )
            assertEquals(null, result.nextCursor)
        } finally {
            builtInProvider.close()
        }
    }

    @Test
    fun realAnimeSearchNetworkFailureIsNotConvertedToAnEmptyResult() = runTest {
        val builtInProvider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No manga request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(
                HttpClient(MockEngine { error("Simulated anime search network failure.") }),
            ) { 1_000L },
            additionalAnimeProviders = emptyMap(),
        )

        try {
            val failure = assertFailsWith<ProviderException> {
                builtInProvider.search("不存在的作品", PageRequest(limit = 20, type = ContentType.ANIME))
            }
            assertEquals(ProviderException.Reason.UNAVAILABLE, failure.reason)
        } finally {
            builtInProvider.close()
        }
    }

    @Test
    fun mirrorSelectionsFlowThroughBuiltInProviderToActualRequestHosts() = runTest {
        val requestedHosts = mutableListOf<String>()
        val copyClient = HttpClient(MockEngine { request ->
            requestedHosts += request.url.host
            val body = when (request.url.encodedPath) {
                "/api/v3/comics" -> CopyMangaFixtures.mangaPage()
                "/api/v3/books" -> CopyMangaFixtures.novelPage()
                else -> error("Unexpected CopyManga request: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val copyProvider = CopyMangaProvider(copyClient) { 1_000L }
        val yinghuaProvider = YinghuaProvider(
            HttpClient(MockEngine { error("Anime provider must not be used by manga requests.") }),
        ) { 1_000L }
        val builtInProvider = BuiltInProvider(
            copyProvider = copyProvider,
            animeProvider = yinghuaProvider,
        )

        try {
            builtInProvider.mirrorSettings.selectMangaMirror("mapi-fgjfghkkcenter")
            builtInProvider.mirrorSettings.selectApiMirror("api-copy2000")

            builtInProvider.catalog(PageRequest(limit = 1, type = ContentType.MANGA))
            builtInProvider.catalog(PageRequest(limit = 1, type = ContentType.LIGHT_NOVEL))

            assertEquals(
                listOf("mapi.fgjfghkkcenter.club", "api.copy2000.online"),
                requestedHosts,
            )
        } finally {
            builtInProvider.close()
        }
    }

    @Test
    fun animeCursorCannotBeResumedWithAnotherAnimeSource() = runTest {
        var bangumiRequestCount = 0
        val bangumiClient = HttpClient(MockEngine {
            bangumiRequestCount++
            respond(
                """{"data":[{"id":42,"type":2,"nsfw":false,"name":"Demo","name_cn":"测试动画"}],"total":2,"offset":0}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        val bangumiProvider = BangumiProvider(
            settingsRepository = InMemoryProviderNetworkSettingsRepository(
                listOf(BangumiProvider.defaultProfile()),
            ),
            client = bangumiClient,
            clock = { 1_000L },
        )
        val builtInProvider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No manga request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(MockEngine { error("A stale cursor must be rejected before requesting Yinghua.") })) { 1_000L },
            bangumiProvider = bangumiProvider,
        )

        try {
            builtInProvider.animeSourceSettings.selectSource(AnimeSourceCatalog.BANGUMI_ID)
            val firstPage = builtInProvider.catalog(PageRequest(limit = 1, type = ContentType.ANIME))
            assertEquals("anime:bangumi:1", firstPage.nextCursor)

            builtInProvider.animeSourceSettings.selectSource(AnimeSourceCatalog.YINGHUA_ID)
            val failure = assertFailsWith<ProviderException> {
                builtInProvider.catalog(
                    PageRequest(limit = 1, cursor = firstPage.nextCursor, type = ContentType.ANIME),
                )
            }

            assertEquals(ProviderException.Reason.INVALID_DATA, failure.reason)
            assertEquals(1, bangumiRequestCount)
        } finally {
            builtInProvider.close()
            bangumiProvider.close()
        }
    }


    @Test
    fun combinedFeedCursorIsBoundToTheSelectedAnimeSource() = runTest {
        val copyProvider = CopyMangaProvider(
            HttpClient(MockEngine { request ->
                val body = when (request.url.encodedPath) {
                    "/api/v3/comics" -> CopyMangaFixtures.mangaPage(total = 3)
                    "/api/v3/books" -> CopyMangaFixtures.novelPage()
                    else -> error("Unexpected CopyManga request: ${request.url.encodedPath}")
                }
                respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }),
        ) { 1_000L }
        val bangumiProvider = BangumiProvider(
            settingsRepository = InMemoryProviderNetworkSettingsRepository(
                listOf(BangumiProvider.defaultProfile()),
            ),
            client = HttpClient(MockEngine {
                respond(
                    """{"data":[{"id":42,"type":2,"nsfw":false,"name":"Demo","name_cn":"测试动画"}],"total":2,"offset":0}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }),
            clock = { 1_000L },
        )
        val builtInProvider = BuiltInProvider(
            copyProvider = copyProvider,
            animeProvider = YinghuaProvider(
                HttpClient(MockEngine { error("A stale aggregate cursor must be rejected before requesting Yinghua.") }),
            ) { 1_000L },
            bangumiProvider = bangumiProvider,
        )

        try {
            builtInProvider.animeSourceSettings.selectSource(AnimeSourceCatalog.BANGUMI_ID)
            val firstPage = builtInProvider.catalog(PageRequest(limit = 4))
            val cursor = firstPage.nextCursor
            assertEquals(true, cursor?.startsWith("v2|s=bangumi|"))

            builtInProvider.animeSourceSettings.selectSource(AnimeSourceCatalog.YINGHUA_ID)
            val failure = assertFailsWith<ProviderException> {
                builtInProvider.catalog(PageRequest(limit = 4, cursor = cursor))
            }
            assertEquals(ProviderException.Reason.INVALID_DATA, failure.reason)
        } finally {
            builtInProvider.close()
            bangumiProvider.close()
        }
    }

}
