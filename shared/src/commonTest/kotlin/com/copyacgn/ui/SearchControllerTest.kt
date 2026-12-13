package com.copyacgn.ui

import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.domain.provider.FilterGroup
import com.copyacgn.domain.provider.FilterOption
import com.copyacgn.domain.provider.FilterOptionsProvider
import com.copyacgn.domain.provider.FilterSelectionMode
import com.copyacgn.domain.provider.FilterTarget
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderFilterOptions
import com.copyacgn.domain.provider.SearchProvider
import com.copyacgn.domain.provider.ProviderRegistry
import com.copyacgn.ui.state.SearchController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SearchControllerTest {
    @Test
    fun openingSearchDoesNotIssueARequest() = runTest {
        val provider = MockProvider()
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { null },
        )

        controller.beginSession()
        advanceUntilIdle()

        assertFalse(controller.state.value.hasSearched)
        assertFalse(controller.state.value.isLoading)
        assertTrue(controller.state.value.results.isEmpty())
        assertTrue(controller.state.value.errorMessage == null)
    }

    @Test
    fun searchLoadsResultsAndTypeChangeIsApplied() = runTest {
        val provider = MockProvider()
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { null },
        )

        controller.beginSession()
        controller.updateQuery("mystery")
        controller.submitSearch()
        advanceUntilIdle()

        assertTrue(controller.state.value.hasSearched)
        assertFalse(controller.state.value.isLoading)
        assertEquals("Moonlit Index", controller.state.value.results.single().title)

        controller.selectType(ContentType.LIGHT_NOVEL)
        advanceUntilIdle()
        assertTrue(controller.state.value.results.all { it.type == ContentType.LIGHT_NOVEL })
    }

    @Test
    fun successfulAnimeSearchWithNoMatchesLeavesErrorStateEmpty() = runTest {
        val provider = MockProvider(works = emptyList(), supportedTypes = setOf(ContentType.ANIME))
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.ANIME },
        )

        controller.beginSession()
        controller.updateQuery("不存在的动漫")
        controller.submitSearch()
        advanceUntilIdle()

        assertTrue(controller.state.value.hasSearched)
        assertTrue(controller.state.value.results.isEmpty())
        assertEquals(null, controller.state.value.errorMessage)
        assertFalse(controller.state.value.isLoading)
    }

    @Test
    fun paginatedAnimeSearchStillMergesLocalFuzzyCandidates() = runTest {
        val providerId = ProviderId("anime-local-candidate-test")
        val provider = object : SearchProvider {
            override val descriptor = ProviderDescriptor(
                providerId,
                "Anime local candidate test",
                setOf(ProviderCapability.SEARCH),
                setOf(ContentType.ANIME),
            )
            override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> =
                Page(emptyList(), nextCursor = "page-2")
        }
        val local = WorkSummary(ContentId("test:anime:one-piece"), ContentType.ANIME, title = "海贼王")
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { providerId },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.ANIME },
            localAnimeCandidates = { listOf(local) },
        )
        controller.beginSession()
        controller.updateQuery("海贼玉")
        controller.submitSearch()
        advanceUntilIdle()
        assertEquals(listOf(local.id), controller.state.value.results.map { it.id })
        assertEquals("page-2", controller.state.value.nextCursor)
        assertEquals(null, controller.state.value.errorMessage)
    }

    @Test
    fun unfilteredSearchMergesAnimeFuzzyMatchesWithOtherRemoteTypes() = runTest {
        val providerId = ProviderId("anime-mixed-local-test")
        val provider = object : SearchProvider {
            override val descriptor = ProviderDescriptor(
                providerId,
                "Mixed local test",
                setOf(ProviderCapability.SEARCH),
                setOf(ContentType.ANIME, ContentType.LIGHT_NOVEL),
            )
            private val remoteNovel = WorkSummary(ContentId("test:novel:remote"), ContentType.LIGHT_NOVEL, title = "远端轻小说")
            override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> = Page(listOf(remoteNovel))
        }
        val localAnime = WorkSummary(ContentId("test:anime:one-piece"), ContentType.ANIME, title = "海贼王")
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { providerId },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { null },
            localAnimeCandidates = { listOf(localAnime) },
        )
        controller.beginSession()
        controller.updateQuery("海贼玉")
        controller.submitSearch()
        advanceUntilIdle()
        assertEquals(setOf(localAnime.id, ContentId("test:novel:remote")), controller.state.value.results.map { it.id }.toSet())
        assertEquals(null, controller.state.value.errorMessage)
    }

    @Test
    fun animeNotFoundIsPresentedAsNoMatchesButNotAnOutage() = runTest {
        val provider = MockProvider(
            failures = mapOf(MockProvider.Operation.SEARCH to ProviderException.Reason.NOT_FOUND),
            supportedTypes = setOf(ContentType.ANIME),
        )
        val local = WorkSummary(ContentId("test:anime:one-piece"), ContentType.ANIME, title = "海贼王")
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.ANIME },
            localAnimeCandidates = { listOf(local) },
        )
        controller.beginSession()
        controller.updateQuery("海贼玉")
        controller.submitSearch()
        advanceUntilIdle()
        assertEquals(listOf(local.id), controller.state.value.results.map { it.id })
        assertEquals(null, controller.state.value.errorMessage)
        assertTrue(controller.state.value.hasSearched)
    }

    @Test
    fun genuineAnimeSourceOutageRemainsAnError() = runTest {
        val provider = MockProvider(
            failures = mapOf(MockProvider.Operation.SEARCH to ProviderException.Reason.UNAVAILABLE),
            supportedTypes = setOf(ContentType.ANIME),
        )
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.ANIME },
        )

        controller.beginSession()
        controller.updateQuery("网络故障测试")
        controller.submitSearch()
        advanceUntilIdle()

        assertTrue(controller.state.value.results.isEmpty())
        assertTrue(controller.state.value.errorMessage?.contains("暂时不可用") == true)
    }

    @Test
    fun endingSessionCancelsAndClearsSearchState() = runTest {
        val provider = MockProvider()
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { null },
        )

        controller.beginSession()
        controller.updateQuery("mystery")
        controller.submitSearch()
        advanceUntilIdle()
        controller.endSession()

        assertEquals("", controller.state.value.query)
        assertTrue(controller.state.value.results.isEmpty())
        assertFalse(controller.state.value.hasSearched)
    }

    @Test
    fun closeCancelsAnInFlightSearchWhenAppScopeIsDisposed() = runTest {
        val providerId = ProviderId("route-close-test")
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val provider = object : SearchProvider, FilterOptionsProvider {
            override val descriptor = ProviderDescriptor(
                providerId,
                "Route close test",
                setOf(ProviderCapability.SEARCH, ProviderCapability.FILTER_OPTIONS),
                setOf(ContentType.ANIME),
            )

            override suspend fun filterOptions(contentType: ContentType) = ProviderFilterOptions(
                providerId,
                contentType,
                emptyList(),
                setOf(FilterTarget.SEARCH),
            )

            override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
        }
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { providerId },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.ANIME },
        )

        controller.beginSession()
        controller.updateQuery("anime")
        controller.submitSearch()
        runCurrent()
        assertTrue(started.isCompleted)
        assertTrue(controller.state.value.isLoading)

        controller.close()
        runCurrent()

        assertTrue(cancelled.isCompleted)
        assertFalse(controller.state.value.isLoading)
        assertFalse(controller.state.value.isLoadingMore)
    }

    @Test
    fun changedSearchFiltersCannotAppendUsingTheOldCursor() = runTest {
        val requests = mutableListOf<PageRequest>()
        val providerId = ProviderId("search-filter-test")
        val provider = object : SearchProvider, FilterOptionsProvider {
            override val descriptor = ProviderDescriptor(
                providerId,
                "Search filter test",
                setOf(ProviderCapability.SEARCH, ProviderCapability.FILTER_OPTIONS),
                setOf(ContentType.ANIME),
            )
            override suspend fun filterOptions(contentType: ContentType) = ProviderFilterOptions(
                providerId,
                contentType,
                listOf(FilterGroup(FilterDimension.GENRE, "标签", FilterSelectionMode.MULTI, listOf(FilterOption("x", "X")))),
                setOf(FilterTarget.SEARCH),
            )
            override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
                requests += request
                return Page(
                    listOf(WorkSummary(ContentId("search-filter-test:anime:${requests.size}"), ContentType.ANIME, title = "Result ${requests.size}")),
                    nextCursor = "next-${requests.size}",
                )
            }
        }
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { providerId },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.ANIME },
        )

        controller.beginSession()
        controller.updateQuery("anime")
        controller.submitSearch()
        advanceUntilIdle()
        assertEquals(1, requests.size)

        controller.toggleFilter(FilterDimension.GENRE, "x")
        assertTrue(controller.state.value.hasUnappliedFilters)
        controller.loadMore()
        advanceUntilIdle()
        assertEquals(1, requests.size, "Load-more must not mix a new filter with the old cursor.")

        controller.applyFilters()
        advanceUntilIdle()
        assertEquals(2, requests.size)
        assertEquals(null, requests.last().cursor, "Applying filters must start a fresh result set.")
        assertEquals(setOf("x"), requests.last().filters.values(FilterDimension.GENRE))
        assertFalse(controller.state.value.hasUnappliedFilters)
    }
    @Test
    fun closeCancelsAnInFlightLoadMoreRequest() = runTest {
        val providerId = ProviderId("route-close-page-test")
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        var requestCount = 0
        val provider = object : SearchProvider {
            override val descriptor = ProviderDescriptor(
                providerId,
                "Route close pagination test",
                setOf(ProviderCapability.SEARCH),
                setOf(ContentType.ANIME),
            )

            override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
                requestCount++
                if (request.cursor != null) {
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                }
                return Page(
                    listOf(WorkSummary(ContentId("route-close-page-test:anime:first"), ContentType.ANIME, title = "First")),
                    nextCursor = "next-page",
                )
            }
        }
        val controller = SearchController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { providerId },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.ANIME },
        )

        controller.beginSession()
        controller.updateQuery("anime")
        controller.submitSearch()
        advanceUntilIdle()
        assertEquals(1, requestCount)
        assertEquals("next-page", controller.state.value.nextCursor)

        controller.loadMore()
        runCurrent()
        assertTrue(started.isCompleted)
        assertTrue(controller.state.value.isLoadingMore)

        controller.close()
        runCurrent()

        assertTrue(cancelled.isCompleted)
        assertFalse(controller.state.value.isLoading)
        assertFalse(controller.state.value.isLoadingMore)
    }

}
