package com.copyacgn.ui

import com.copyacgn.data.provider.MockCatalogFixture
import com.copyacgn.data.provider.MockProvider
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.*
import com.copyacgn.ui.state.*
import kotlin.test.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class AppControllerTest {
    @Test fun catalogLoadsAndTypeFiltersRealProviderData() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler))); advanceUntilIdle()
        assertEquals(3, controller.state.value.catalog.size); assertEquals(3, controller.state.value.visibleCatalog.size)
        assertFalse(controller.state.value.isCatalogLoading)
        controller.selectType(ContentType.LIGHT_NOVEL)
        assertEquals(listOf(MockCatalogFixture.lightNovel.summary.id), controller.state.value.visibleCatalog.map { it.id })
        controller.selectType(null); assertEquals(3, controller.state.value.visibleCatalog.size)
    }
    @Test fun searchUsesRepositoryAndBlankQueryResetsResults() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler))); advanceUntilIdle()
        controller.openSearch(); controller.updateQuery("mystery"); controller.submitSearch(); advanceUntilIdle()
        assertEquals(AppDestination.Search, controller.state.value.destination)
        assertTrue(controller.state.value.hasSearched)
        assertEquals("Moonlit Index", controller.state.value.searchResults.single().title)
        controller.updateQuery(""); assertFalse(controller.state.value.hasSearched); assertTrue(controller.state.value.searchResults.isEmpty())
    }
    @Test fun detailAddToLibraryAndPinUpdateVisibleState() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler))); advanceUntilIdle()
        val id = MockCatalogFixture.lightNovel.summary.id
        controller.openWork(id); advanceUntilIdle()
        assertIs<AppDestination.Detail>(controller.state.value.destination)
        assertEquals(2, controller.state.value.detail?.structure?.chapters?.size)
        controller.toggleCurrentLibraryEntry(); advanceUntilIdle(); assertTrue(id in controller.state.value.libraryIds)
        controller.setPinned(id, true); advanceUntilIdle(); assertTrue(controller.state.value.library.single { it.contentId == id }.pinned)
        controller.toggleCurrentLibraryEntry(); advanceUntilIdle(); assertFalse(id in controller.state.value.libraryIds)
    }
    @Test fun pinnedEntriesAppearBeforeUnpinnedEntries() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler))); advanceUntilIdle()
        val manga = MockCatalogFixture.manga.summary.id; val novel = MockCatalogFixture.lightNovel.summary.id
        controller.openWork(manga); advanceUntilIdle(); controller.toggleCurrentLibraryEntry(); advanceUntilIdle()
        controller.openWork(novel); advanceUntilIdle(); controller.toggleCurrentLibraryEntry(); advanceUntilIdle()
        assertEquals(listOf(novel, manga), controller.state.value.library.map { it.contentId })
        controller.setPinned(manga, true); advanceUntilIdle()
        assertEquals(listOf(manga, novel), controller.state.value.library.map { it.contentId })
    }
    @Test fun providerSwitchClearsStaleContentAndLoadsSelectedProvider() = runTest {
        val second = MockProvider(listOf(MockCatalogFixture.manga), providerId = "second", displayName = "Second Fixtures")
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)), listOf(MockProvider(), second)); advanceUntilIdle()
        controller.openWork(MockCatalogFixture.lightNovel.summary.id); advanceUntilIdle(); assertTrue(controller.state.value.detail != null)
        controller.selectProvider(ProviderId("second")); advanceUntilIdle()
        assertEquals(ProviderId("second"), controller.state.value.currentProviderId)
        assertEquals("Second Fixtures", controller.state.value.providerDisplayName)
        assertEquals(listOf(MockCatalogFixture.manga.summary.id), controller.state.value.catalog.map { it.id })
        assertNull(controller.state.value.detail); assertEquals(AppDestination.Main, controller.state.value.destination)
        assertEquals(2, controller.state.value.availableProviders.size)
    }
    @Test fun navigationAndThemeControlsDoNotEraseCatalog() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler))); advanceUntilIdle()
        controller.selectTab(AppTab.LIBRARY); assertEquals(AppTab.LIBRARY, controller.state.value.selectedTab)
        controller.setDarkThemeOverride(true); assertEquals(true, controller.state.value.darkThemeOverride)
        assertEquals(3, controller.state.value.catalog.size)
        controller.openSearch(); controller.navigateBack(); assertEquals(AppDestination.Main, controller.state.value.destination)
        assertNull(controller.state.value.detail)
    }
    @Test fun animeIsAnIndependentBrowsableBranchWithEpisodeStructure() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler))); advanceUntilIdle()
        controller.selectType(ContentType.ANIME)
        assertEquals(listOf(MockCatalogFixture.anime.summary.id), controller.state.value.visibleCatalog.map { it.id })
        assertTrue(controller.state.value.supportsSelectedType)
        controller.openWork(MockCatalogFixture.anime.summary.id); advanceUntilIdle()
        val structure = assertIs<com.copyacgn.domain.model.ContentStructure.Anime>(controller.state.value.detail?.structure)
        assertEquals(2, structure.episodes.size)
        assertEquals(listOf("Departure", "Above the Clouds"), structure.episodes.map { it.title })
    }
    @Test fun searchPassesSelectedTypeToProviderRequest() = runTest {
        val searchRequests = mutableListOf<PageRequest>()
        val provider = object : CatalogProvider, SearchProvider {
            override val descriptor = ProviderDescriptor(
                id = ProviderId("recording"),
                displayName = "Recording Provider",
                capabilities = setOf(ProviderCapability.CATALOG, ProviderCapability.SEARCH),
            )
            override suspend fun catalog(request: PageRequest) = Page(MockCatalogFixture.works.map { it.summary })
            override suspend fun search(query: String, request: PageRequest): Page<com.copyacgn.domain.model.WorkSummary> {
                searchRequests += request
                return Page(listOf(MockCatalogFixture.anime.summary))
            }
        }
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)), listOf(provider))
        advanceUntilIdle()
        controller.selectType(ContentType.ANIME)
        controller.openSearch(); controller.updateQuery("Sky"); controller.submitSearch(); advanceUntilIdle()
        assertEquals(listOf(ContentType.ANIME), searchRequests.map { it.type })
        assertEquals(listOf(MockCatalogFixture.anime.summary.id), controller.state.value.searchResults.map { it.id })
    }
    @Test fun unsupportedAnimeSearchDoesNotCallProviderSearch() = runTest {
        val provider = MockProvider(supportedTypes = setOf(ContentType.MANGA, ContentType.LIGHT_NOVEL))
        val controller = AppController(
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            listOf(provider),
        )
        advanceUntilIdle()
        controller.selectType(ContentType.ANIME)
        controller.openSearch()
        controller.updateQuery("Sky")
        controller.submitSearch(); advanceUntilIdle()
        assertFalse(controller.state.value.supportsSelectedType)
        assertTrue(controller.state.value.hasSearched)
        assertFalse(controller.state.value.isSearching)
        assertTrue(controller.state.value.searchResults.isEmpty())
        assertNull(controller.state.value.errorMessage)
    }
}
