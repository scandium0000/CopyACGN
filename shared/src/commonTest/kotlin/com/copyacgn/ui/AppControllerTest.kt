package com.copyacgn.ui

import com.copyacgn.data.provider.MockCatalogFixture
import com.copyacgn.domain.model.ContentType
import com.copyacgn.ui.state.AppController
import com.copyacgn.ui.state.AppDestination
import com.copyacgn.ui.state.AppTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class AppControllerTest {
    @Test
    fun catalogLoadsAndTypeFiltersRealProviderData() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        advanceUntilIdle()

        assertEquals(3, controller.state.value.catalog.size)
        assertEquals(3, controller.state.value.visibleCatalog.size)
        assertFalse(controller.state.value.isCatalogLoading)

        controller.selectType(ContentType.LIGHT_NOVEL)
        assertEquals(
            listOf(MockCatalogFixture.lightNovel.summary.id),
            controller.state.value.visibleCatalog.map { it.id },
        )

        controller.selectType(null)
        assertEquals(3, controller.state.value.visibleCatalog.size)
    }

    @Test
    fun searchUsesRepositoryAndBlankQueryResetsResults() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        advanceUntilIdle()

        controller.openSearch()
        controller.updateQuery("mystery")
        controller.submitSearch()
        advanceUntilIdle()

        assertEquals(AppDestination.Search, controller.state.value.destination)
        assertTrue(controller.state.value.hasSearched)
        assertEquals("Moonlit Index", controller.state.value.searchResults.single().title)

        controller.updateQuery("")
        assertFalse(controller.state.value.hasSearched)
        assertTrue(controller.state.value.searchResults.isEmpty())
    }

    @Test
    fun detailAddToLibraryAndPinUpdateVisibleState() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        advanceUntilIdle()
        val contentId = MockCatalogFixture.lightNovel.summary.id

        controller.openWork(contentId)
        advanceUntilIdle()
        assertIs<AppDestination.Detail>(controller.state.value.destination)
        assertEquals(2, controller.state.value.detail?.structure?.chapters?.size)

        controller.toggleCurrentLibraryEntry()
        advanceUntilIdle()
        assertTrue(contentId in controller.state.value.libraryIds)

        controller.setPinned(contentId, true)
        advanceUntilIdle()
        assertTrue(controller.state.value.library.single { it.contentId == contentId }.pinned)

        controller.toggleCurrentLibraryEntry()
        advanceUntilIdle()
        assertFalse(contentId in controller.state.value.libraryIds)
    }

    @Test
    fun pinnedEntriesAppearBeforeUnpinnedEntries() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        advanceUntilIdle()
        val manga = MockCatalogFixture.manga.summary.id
        val novel = MockCatalogFixture.lightNovel.summary.id

        controller.openWork(manga)
        advanceUntilIdle()
        controller.toggleCurrentLibraryEntry()
        advanceUntilIdle()
        controller.openWork(novel)
        advanceUntilIdle()
        controller.toggleCurrentLibraryEntry()
        advanceUntilIdle()
        assertEquals(listOf(novel, manga), controller.state.value.library.map { it.contentId })

        controller.setPinned(manga, true)
        advanceUntilIdle()
        assertEquals(listOf(manga, novel), controller.state.value.library.map { it.contentId })
    }

    @Test
    fun navigationAndThemeControlsDoNotEraseCatalog() = runTest {
        val controller = AppController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        advanceUntilIdle()

        controller.selectTab(AppTab.LIBRARY)
        assertEquals(AppTab.LIBRARY, controller.state.value.selectedTab)
        controller.setDarkThemeOverride(true)
        assertEquals(true, controller.state.value.darkThemeOverride)
        assertEquals(3, controller.state.value.catalog.size)

        controller.openSearch()
        controller.navigateBack()
        assertEquals(AppDestination.Main, controller.state.value.destination)
        assertNull(controller.state.value.detail)
    }
}
