package com.copyacgn.data.provider

import com.copyacgn.data.provider.age.AgeProvider
import com.copyacgn.data.provider.anime.AnimeSourceCatalog
import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.data.provider.omofun.OmoFunProvider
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
    fun onlyYinghuaAgeAndOmoFunAreRegisteredAsSelectableAnimeSources() {
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L },
        )

        try {
            assertEquals(
                listOf(AnimeSourceCatalog.YINGHUA_ID, AnimeSourceCatalog.AGE_ID, AnimeSourceCatalog.OMOFUN_ID),
                provider.availableAnimeSources.map { it.id },
            )
            provider.animeSourceSettings.selectSource(AnimeSourceCatalog.AGE_ID)
            provider.animeSourceSettings.selectSource(AnimeSourceCatalog.OMOFUN_ID)
            assertFailsWith<IllegalArgumentException> { provider.animeSourceSettings.selectSource("gugufan") }
        } finally {
            provider.close()
        }
    }

    @Test
    fun ageSourceUsesItsJsonApiAndOwnWorkIdNamespace() = runTest {
        val requestedHosts = mutableListOf<String>()
        val requestedPaths = mutableListOf<String>()
        val ageProvider = AgeProvider(HttpClient(MockEngine { request ->
            requestedHosts += request.url.host
            requestedPaths += request.url.encodedPath
            val body = when (request.url.encodedPath) {
                "/v2/catalog" -> """{"total":1,"videos":[{"id":20260286,"name":"AGE作品"}]}"""
                "/v2/detail/20260286" -> """{"video":{"id":20260286,"name":"AGE作品","playlists":{}}}"""
                else -> error("Unexpected AGE endpoint: ${request.url.encodedPath}")
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8"))
        })) { 1_000L }
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No manga request expected.") })) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(MockEngine { error("Yinghua must not receive AGE requests.") })) { 1_000L },
            additionalAnimeProviders = mapOf(AnimeSourceCatalog.AGE_ID to ageProvider),
        )

        try {
            provider.animeSourceSettings.selectSource(AnimeSourceCatalog.AGE_ID)
            val page = provider.catalog(PageRequest(limit = 1, type = ContentType.ANIME))
            val detail = provider.workDetail(ContentId("age:anime:20260286"))
            assertEquals("age:anime:20260286", page.items.single().id.value)
            assertEquals("AGE作品", detail.summary.title)
            assertEquals(listOf("api.agedm.io", "api.agedm.io"), requestedHosts)
            assertEquals(listOf("/v2/catalog", "/v2/detail/20260286"), requestedPaths)
        } finally {
            provider.close()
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

    @Test
    fun primaryAnimeProviderMustMatchTheYinghuaRegistrationKey() {
        val mismatchedPrimary = OmoFunProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L }
        val copyProvider = CopyMangaProvider(HttpClient(MockEngine { error("No request expected.") })) { 1_000L }
        try {
            assertFailsWith<IllegalArgumentException> {
                BuiltInProvider(copyProvider = copyProvider, animeProvider = mismatchedPrimary, additionalAnimeProviders = emptyMap())
            }
        } finally {
            mismatchedPrimary.close()
            copyProvider.close()
        }
    }
}
