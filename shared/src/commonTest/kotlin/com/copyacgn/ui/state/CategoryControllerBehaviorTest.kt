package com.copyacgn.ui.state

import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderId
import com.copyacgn.domain.provider.ProviderRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryControllerBehaviorTest {
    private class PagingProvider(val requests: MutableList<PageRequest>) : CatalogProvider {
        override val descriptor = ProviderDescriptor(
            id = ProviderId("category-refresh-test"),
            displayName = "Category refresh test",
            capabilities = setOf(ProviderCapability.CATALOG),
            supportedTypes = setOf(ContentType.MANGA),
        )

        override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
            requests += request
            val index = requests.size
            val work = WorkSummary(
                id = ContentId("category-refresh-test:manga:$index"),
                type = ContentType.MANGA,
                title = "Work $index",
            )
            return Page(listOf(work), nextCursor = if (request.cursor == null) "next" else null)
        }
    }

    @Test
    fun freshSessionPrefersMangaWhenSupported() = runTest {
        val provider = MockProvider(
            supportedTypes = setOf(ContentType.ANIME, ContentType.LIGHT_NOVEL, ContentType.MANGA),
        )
        val supportedTypes = provider.descriptor.supportedTypes
        val controller = CategoryController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { supportedTypes },
            initialSelectedType = { null },
        )

        controller.beginSession()
        assertEquals(ContentType.MANGA, controller.state.value.selectedType)
        advanceUntilIdle()
        controller.close()
    }

    @Test
    fun freshSessionFallsBackToFirstDeclaredSupportedType() = runTest {
        val provider = MockProvider(
            supportedTypes = setOf(ContentType.ANIME, ContentType.LIGHT_NOVEL),
        )
        val supportedTypes = provider.descriptor.supportedTypes
        val controller = CategoryController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { supportedTypes },
            initialSelectedType = { null },
        )

        controller.beginSession()
        assertEquals(ContentType.LIGHT_NOVEL, controller.state.value.selectedType)
        advanceUntilIdle()
        controller.close()
    }
    @Test
    fun refreshStartsAtFirstPageInsteadOfContinuingPagination() = runTest {
        val requests = mutableListOf<PageRequest>()
        val provider = PagingProvider(requests)
        val controller = CategoryController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { null },
        )

        controller.beginSession()
        advanceUntilIdle()
        controller.loadMore()
        advanceUntilIdle()
        controller.refresh()
        advanceUntilIdle()

        assertEquals(listOf(null, "next", null), requests.map { it.cursor })
        controller.close()
    }

}
