package com.copyacgn.ui.state

import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.ProviderRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryControllerTest {
    @Test
    fun beginSessionDoesNotResetFiltersWhenRestoringSameProviderTab() = runTest {
        val provider = MockProvider()
        val supportedTypes = provider.descriptor.supportedTypes
        val nextType = supportedTypes.firstOrNull() ?: ContentType.MANGA
        val controller = CategoryController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { supportedTypes },
            initialSelectedType = { null },
        )

        controller.beginSession()
        advanceUntilIdle()
        controller.selectType(nextType)
        advanceUntilIdle()
        val resultsBeforeRestore = controller.state.value.results

        // This is what happens when a saved bottom-tab destination re-enters composition.
        controller.beginSession()
        advanceUntilIdle()

        assertEquals(nextType, controller.state.value.selectedType)
        assertEquals(resultsBeforeRestore, controller.state.value.results)
        assertTrue(controller.state.value.supportedTypes == supportedTypes)
    }
}
