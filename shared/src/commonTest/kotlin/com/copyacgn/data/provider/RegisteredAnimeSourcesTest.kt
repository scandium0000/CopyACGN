package com.copyacgn.data.provider

import com.copyacgn.data.provider.anime.AnimeSourceCatalog
import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.data.provider.yinghua.SakuraCompatibleAnimeProvider
import com.copyacgn.data.provider.yinghua.YinghuaFixtures
import com.copyacgn.data.provider.yinghua.YinghuaProvider
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.PageRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RegisteredAnimeSourcesTest {
    @Test
    fun allUserVerifiedSitesAreRegisteredAsSelectableAnimeProviders() {
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L },
        )

        try {
            assertEquals(
                listOf(
                    AnimeSourceCatalog.YINGHUA_ID,
                    AnimeSourceCatalog.AGE_ID,
                    AnimeSourceCatalog.GUGUFAN_ID,
                    AnimeSourceCatalog.DILIDILI_ID,
                    AnimeSourceCatalog.CRCEF_ID,
                    AnimeSourceCatalog.OMOFUN_ID,
                ),
                provider.availableAnimeSources.map { it.id },
            )

            listOf(
                AnimeSourceCatalog.AGE_ID,
                AnimeSourceCatalog.GUGUFAN_ID,
                AnimeSourceCatalog.DILIDILI_ID,
                AnimeSourceCatalog.CRCEF_ID,
                AnimeSourceCatalog.OMOFUN_ID,
            ).forEach(provider.animeSourceSettings::selectSource)
        } finally {
            provider.close()
        }
    }

    @Test
    fun selectedSourceReceivesCatalogAndDetailRequestsThroughBuiltInProvider() = runTest {
        val ageProvider = SakuraCompatibleAnimeProvider(
            client = HttpClient(MockEngine { request ->
                val path = request.url.encodedPath.trimEnd('/').ifEmpty { "/" }
                val body = when (path) {
                    "/" -> YinghuaFixtures.catalog
                    "/p/71106" -> YinghuaFixtures.detail
                    else -> error("Unexpected AGE request: $path")
                }
                respond(body, headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
            }),
            clock = { 1_000L },
            sourceId = AnimeSourceCatalog.AGE_ID,
            sourceName = "AGE 动漫",
            baseUrl = "https://agedm.io",
        )
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No manga request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(MockEngine { error("Yinghua must not receive AGE requests.") })) { 1_000L },
            additionalAnimeProviders = mapOf(AnimeSourceCatalog.AGE_ID to ageProvider),
        )

        try {
            provider.animeSourceSettings.selectSource(AnimeSourceCatalog.AGE_ID)
            val page = provider.catalog(PageRequest(limit = 1, type = ContentType.ANIME))
            val detail = provider.workDetail(ContentId("age:anime:71106"))

            assertEquals("age:anime:71106", page.items.single().id.value)
            assertEquals("age:anime:71106", detail.summary.id.value)
        } finally {
            provider.close()
        }
    }

    @Test
    fun primaryAnimeProviderMustMatchTheYinghuaRegistrationKey() {
        val mismatchedPrimary = SakuraCompatibleAnimeProvider(
            client = HttpClient(MockEngine { error("No request expected.") }),
            sourceId = "not-yinghua",
            sourceName = "Mismatched provider",
            baseUrl = "https://example.com",
        )

        val copyProvider = CopyMangaProvider(
            HttpClient(MockEngine { error("No request expected.") }),
        ) { 1_000L }

        try {
            assertFailsWith<IllegalArgumentException> {
                BuiltInProvider(
                    copyProvider = copyProvider,
                    animeProvider = mismatchedPrimary,
                    additionalAnimeProviders = emptyMap(),
                )
            }
        } finally {
            mismatchedPrimary.close()
            copyProvider.close()
        }
    }

    @Test
    fun unregisteredAnimeSourceCannotBeSelected() {
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L },
        )

        try {
            assertFailsWith<IllegalArgumentException> {
                provider.animeSourceSettings.selectSource("unknown-anime-source")
            }
        } finally {
            provider.close()
        }
    }
}
