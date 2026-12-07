package com.copyacgn.ui.state

import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeControllerTest {
    private class PagingProvider(
        val requests: MutableList<PageRequest> = mutableListOf(),
    ) : CatalogProvider {
        var failNextContinuation = false
        var repeatContinuationCursor = false
        /** Optional gate used to keep a continuation request in flight during concurrency tests. */
        var continuationGate: CompletableDeferred<Unit>? = null
        override val descriptor = ProviderDescriptor(
            id = ProviderId("home-paging"),
            displayName = "Home Paging Provider",
            capabilities = setOf(ProviderCapability.CATALOG),
            supportedTypes = ContentType.entries.toSet(),
        )

        override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
            requests += request
            if (request.cursor != null && failNextContinuation) {
                failNextContinuation = false
                throw ProviderException(ProviderException.Reason.UNAVAILABLE, "Temporary page failure")
            }
            if (request.cursor != null) {
                continuationGate?.let { gate ->
                    gate.await()
                    if (continuationGate === gate) continuationGate = null
                }
            }
            val type = requireNotNull(request.type)
            val pageIndex = if (request.cursor == null) 0 else 1
            val work = WorkSummary(
                id = ContentId("home-paging:${type.name.lowercase()}:$pageIndex"),
                type = type,
                title = "${type.name} page $pageIndex",
            )
            return Page(
                items = listOf(work),
                nextCursor = when {
                    pageIndex == 0 -> "next-${type.name.lowercase()}"
                    repeatContinuationCursor -> request.cursor
                    else -> null
                },
            )
        }
    }

    @Test
    fun beginSessionLoadsEverySupportedTypeWithIndependentRequests() = runTest {
        val provider = PagingProvider()
        val controller = HomeController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
        )

        controller.beginSession()
        advanceUntilIdle()

        assertEquals(ContentType.entries.toSet(), controller.state.value.shelves.keys)
        assertEquals(ContentType.entries.toSet(), provider.requests.mapNotNull { it.type }.toSet())
        assertTrue(controller.state.value.shelves.values.all { it.items.size == 1 })
        assertTrue(controller.state.value.shelves.values.all { it.nextCursor != null })
        controller.close()
    }

    @Test
    fun loadingMoreOneShelfDoesNotChangeOtherShelves() = runTest {
        val provider = PagingProvider()
        val controller = HomeController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
        )

        controller.beginSession()
        advanceUntilIdle()
        val novelBefore = controller.state.value.shelves.getValue(ContentType.LIGHT_NOVEL)
        val animeBefore = controller.state.value.shelves.getValue(ContentType.ANIME)

        controller.loadMore(ContentType.MANGA)
        advanceUntilIdle()

        val mangaAfter = controller.state.value.shelves.getValue(ContentType.MANGA)
        assertEquals(2, mangaAfter.items.size)
        assertNull(mangaAfter.nextCursor)
        assertEquals(novelBefore, controller.state.value.shelves.getValue(ContentType.LIGHT_NOVEL))
        assertEquals(animeBefore, controller.state.value.shelves.getValue(ContentType.ANIME))
        assertTrue(provider.requests.filter { it.type == ContentType.MANGA }.map { it.cursor } == listOf(null, "next-manga"))
        controller.close()
    }

    @Test
    fun refreshRestartsEachSupportedShelfAtItsFirstPage() = runTest {
        val provider = PagingProvider()
        val controller = HomeController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
        )

        controller.beginSession()
        advanceUntilIdle()
        controller.loadMore(ContentType.ANIME)
        advanceUntilIdle()
        controller.refresh()
        advanceUntilIdle()

        assertEquals(listOf(null, "next-anime", null), provider.requests.filter { it.type == ContentType.ANIME }.map { it.cursor })
        assertTrue(controller.state.value.shelves.values.all { it.items.size == 1 })
        assertTrue(controller.state.value.shelves.values.all { it.nextCursor != null })
        controller.close()
    }

    @Test
    fun failedLoadMoreStopsAutomaticRequestsUntilManualRetry() = runTest {
        val provider = PagingProvider()
        val controller = HomeController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
        )

        controller.beginSession()
        advanceUntilIdle()
        provider.failNextContinuation = true

        controller.loadMore(ContentType.MANGA)
        advanceUntilIdle()
        val failedShelf = controller.state.value.shelves.getValue(ContentType.MANGA)
        assertNotNull(failedShelf.errorMessage)
        assertEquals(2, provider.requests.count { it.type == ContentType.MANGA })

        // A scroll callback after the failure must not trigger another request.
        controller.loadMore(ContentType.MANGA)
        advanceUntilIdle()
        assertEquals(2, provider.requests.count { it.type == ContentType.MANGA })

        // Hold the continuation open so the second retry really happens while the
        // first request is in flight. UnconfinedTestDispatcher otherwise completes
        // the fake provider call before the second retry is invoked.
        val continuationGate = CompletableDeferred<Unit>()
        provider.continuationGate = continuationGate

        // The explicit retry action retries the retained cursor.
        controller.retry(ContentType.MANGA)
        assertTrue(controller.state.value.shelves.getValue(ContentType.MANGA).isLoadingMore)
        assertEquals(3, provider.requests.count { it.type == ContentType.MANGA })

        // A second tap while the request is suspended must not cancel or reissue it.
        controller.retry(ContentType.MANGA)
        assertEquals(3, provider.requests.count { it.type == ContentType.MANGA })

        continuationGate.complete(Unit)
        advanceUntilIdle()
        val recoveredShelf = controller.state.value.shelves.getValue(ContentType.MANGA)
        assertEquals(2, recoveredShelf.items.size)
        assertNull(recoveredShelf.errorMessage)
        assertNull(recoveredShelf.nextCursor)
        assertEquals(3, provider.requests.count { it.type == ContentType.MANGA })
        controller.close()
    }

    @Test
    fun repeatedPaginationCursorStopsTheShelfAndReportsAnError() = runTest {
        val provider = PagingProvider().apply { repeatContinuationCursor = true }
        val controller = HomeController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
        )

        controller.beginSession()
        advanceUntilIdle()
        controller.loadMore(ContentType.MANGA)
        advanceUntilIdle()

        val shelf = controller.state.value.shelves.getValue(ContentType.MANGA)
        assertEquals(2, shelf.items.size)
        assertNull(shelf.nextCursor)
        assertTrue(shelf.errorMessage?.contains("重复分页游标") == true)
        val mangaRequestCount = provider.requests.count { it.type == ContentType.MANGA }

        controller.loadMore(ContentType.MANGA)
        advanceUntilIdle()
        assertEquals(mangaRequestCount, provider.requests.count { it.type == ContentType.MANGA })
        controller.close()
    }

    @Test
    fun unsupportedTypesDoNotCreateHomeShelves() = runTest {
        val provider = PagingProvider()
        val supported = setOf(ContentType.MANGA, ContentType.LIGHT_NOVEL)
        val controller = HomeController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { supported },
        )

        controller.beginSession()
        advanceUntilIdle()

        assertEquals(supported, controller.state.value.shelves.keys)
        assertFalse(provider.requests.any { it.type == ContentType.ANIME })
        assertNotNull(controller.state.value.shelves[ContentType.MANGA])
        controller.close()
    }
}
