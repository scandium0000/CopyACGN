package com.copyacgn.ui.state

import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.model.ProviderId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppControllerLazyCatalogTest {
    private class RecordingProvider(
        val requests: MutableList<PageRequest> = mutableListOf(),
        providerId: String = "lazy-catalog-test",
        displayName: String = "Lazy catalog test",
    ) : CatalogProvider {
        override val descriptor = ProviderDescriptor(
            id = ProviderId(providerId),
            displayName = displayName,
            capabilities = setOf(ProviderCapability.CATALOG),
            supportedTypes = ContentType.entries.toSet(),
        )

        override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
            requests += request
            return Page(emptyList())
        }
    }

    @Test
    fun appCanDeferLegacyMixedCatalogUntilRankOrLibraryNeedsIt() = runTest {
        val provider = RecordingProvider()
        val controller = AppController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            providers = listOf(provider),
            autoLoadCatalog = false,
        )
        advanceUntilIdle()
        assertTrue(provider.requests.isEmpty())

        controller.refreshCatalog()
        advanceUntilIdle()
        assertEquals(1, provider.requests.size)
        assertEquals(null, provider.requests.single().type)
    }

    @Test
    fun ensureCatalogLoadedRequestsOncePerProviderButExplicitRefreshStillWorks() = runTest {
        val provider = RecordingProvider()
        val controller = AppController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            providers = listOf(provider),
            autoLoadCatalog = false,
        )

        controller.ensureCatalogLoaded()
        advanceUntilIdle()
        controller.ensureCatalogLoaded()
        advanceUntilIdle()
        assertEquals(1, provider.requests.size)

        controller.refreshCatalog()
        advanceUntilIdle()
        assertEquals(2, provider.requests.size)
    }

    @Test
    fun ensureCatalogLoadsAgainAfterProviderSwitch() = runTest {
        val firstProvider = RecordingProvider()
        val secondProvider = RecordingProvider(
            providerId = "lazy-catalog-test-second",
            displayName = "Second lazy catalog test",
        )
        val controller = AppController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            providers = listOf(firstProvider, secondProvider),
            autoLoadCatalog = false,
        )

        controller.ensureCatalogLoaded()
        advanceUntilIdle()
        controller.selectProvider(secondProvider.descriptor.id)
        controller.ensureCatalogLoaded()
        advanceUntilIdle()

        assertEquals(1, firstProvider.requests.size)
        assertEquals(1, secondProvider.requests.size)
    }
}
