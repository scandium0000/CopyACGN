package com.copyacgn.data.provider

import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.data.provider.yinghua.YinghuaProvider
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.CatalogFilter
import com.copyacgn.domain.provider.FilterDimension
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
import kotlin.test.assertTrue

class BuiltInFilterOptionsTest {
    @Test
    fun defaultProviderDelegatesCopyMangaFiltersWithItsOwnProviderId() = runTest {
        val copyEngine = MockEngine { request ->
            assertEquals("/api/v3/h5/filter/comic/tags", request.url.encodedPath)
            respond(
                """{"code":200,"message":"ok","results":{"theme":[{"path_word":"fantasy","name":"奇幻"}],"top":[{"path_word":"finish","name":"已完结"}]}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val animeEngine = MockEngine { error("No anime request is expected") }
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(copyEngine)) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(animeEngine)) { 1_000L },
        )

        val options = provider.filterOptions(ContentType.MANGA)

        assertEquals(BuiltInProvider.PROVIDER_ID, options.providerId)
        assertEquals(ContentType.MANGA, options.contentType)
        assertTrue(options.groups.any { group ->
            group.dimension == FilterDimension.GENRE && group.options.any { it.value == "fantasy" }
        })
        assertTrue(ProviderCapability.FILTER_OPTIONS in provider.descriptor.capabilities)
        provider.close()
    }

    @Test
    fun combinedProviderRejectsFiltersWithoutASelectedContentType() = runTest {
        var copyRequests = 0
        var animeRequests = 0
        val copyEngine = MockEngine { copyRequests++; error("No request expected") }
        val animeEngine = MockEngine { animeRequests++; error("No request expected") }
        val provider = BuiltInProvider(
            copyProvider = CopyMangaProvider(HttpClient(copyEngine)) { 1_000L },
            animeProvider = YinghuaProvider(HttpClient(animeEngine)) { 1_000L },
        )

        val failure = assertFailsWith<ProviderException> {
            provider.catalog(
                PageRequest(
                    filters = CatalogFilter(
                        selected = mapOf(FilterDimension.GENRE to setOf("fantasy")),
                    ),
                ),
            )
        }

        assertEquals(ProviderException.Reason.UNSUPPORTED_CAPABILITY, failure.reason)
        assertEquals(0, copyRequests)
        assertEquals(0, animeRequests)
        provider.close()
    }
}
