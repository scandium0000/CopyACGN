package com.copyacgn.ui

import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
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
import com.copyacgn.domain.provider.ProviderFilterOptions
import com.copyacgn.domain.provider.ProviderRegistry
import com.copyacgn.ui.state.CategoryController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryControllerTest {
    private class FilterCatalogProvider(
        val requests: MutableList<PageRequest>,
        val groups: List<FilterGroup>,
    ) : CatalogProvider, FilterOptionsProvider {
        override val descriptor = ProviderDescriptor(
            id = ProviderId("filter-test"),
            displayName = "Filter test",
            capabilities = setOf(ProviderCapability.CATALOG, ProviderCapability.FILTER_OPTIONS),
            supportedTypes = setOf(ContentType.MANGA),
        )

        override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
            requests += request
            return Page(listOf(WorkSummary(ContentId("filter-test:manga:one"), ContentType.MANGA, title = "One")), nextCursor = "next")
        }

        override suspend fun filterOptions(contentType: ContentType): ProviderFilterOptions = ProviderFilterOptions(
            providerId = descriptor.id,
            contentType = contentType,
            groups = groups,
            targets = setOf(FilterTarget.CATALOG),
        )
    }

    @Test
    fun catalogUsesProviderOwnedDynamicFilterOptions() = runTest {
        val groups = listOf(
            FilterGroup(FilterDimension.GENRE, "题材", FilterSelectionMode.SINGLE, listOf(FilterOption("fantasy", "奇幻"))),
            FilterGroup(
                FilterDimension.REGION, "地区", FilterSelectionMode.SINGLE, listOf(FilterOption("korea", "韩漫")),
                mutuallyExclusiveDimensions = setOf(FilterDimension.STATUS),
            ),
            FilterGroup(
                FilterDimension.STATUS, "状态", FilterSelectionMode.SINGLE, listOf(FilterOption("finish", "已完结")),
                mutuallyExclusiveDimensions = setOf(FilterDimension.REGION),
            ),
        )
        val requests = mutableListOf<PageRequest>()
        val provider = FilterCatalogProvider(requests, groups)
        val controller = CategoryController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            currentProviderId = { provider.descriptor.id },
            supportedTypes = { provider.descriptor.supportedTypes },
            initialSelectedType = { ContentType.MANGA },
        )

        controller.beginSession()
        advanceUntilIdle()
        assertEquals(setOf(FilterDimension.GENRE, FilterDimension.REGION, FilterDimension.STATUS), controller.state.value.filterOptions?.groups?.map { it.dimension }?.toSet())
        assertTrue(controller.state.value.results.isNotEmpty())

        controller.toggleFilter(FilterDimension.GENRE, "fantasy")
        controller.toggleFilter(FilterDimension.REGION, "korea")
        assertTrue(controller.state.value.hasUnappliedFilters)
        controller.loadMore()
        advanceUntilIdle()
        assertEquals(1, requests.size, "Unapplied filters must not append a page from the previous result set.")

        controller.applyFilters()
        advanceUntilIdle()
        val applied = requests.last().filters
        assertEquals(setOf("fantasy"), applied.values(FilterDimension.GENRE))
        assertEquals(setOf("korea"), applied.values(FilterDimension.REGION))
        assertFalse(controller.state.value.hasUnappliedFilters)

        controller.toggleFilter(FilterDimension.STATUS, "finish")
        assertTrue(controller.state.value.selectedFilters[FilterDimension.REGION].isNullOrEmpty())
        assertEquals(setOf("finish"), controller.state.value.selectedFilters[FilterDimension.STATUS])
        controller.close()
    }

    @Test
    fun unsupportedSearchOnlyFiltersAreNotShownInCatalog() = runTest {
        val provider = object : CatalogProvider, FilterOptionsProvider {
            override val descriptor = ProviderDescriptor(
                ProviderId("search-only"), "Search only",
                setOf(ProviderCapability.CATALOG, ProviderCapability.FILTER_OPTIONS),
                setOf(ContentType.ANIME),
            )
            override suspend fun catalog(request: PageRequest) = Page(emptyList<WorkSummary>())
            override suspend fun filterOptions(contentType: ContentType) = ProviderFilterOptions(
                descriptor.id,
                contentType,
                listOf(FilterGroup(FilterDimension.GENRE, "标签", FilterSelectionMode.MULTI, listOf(FilterOption("x", "X")))),
                targets = setOf(FilterTarget.SEARCH),
            )
        }
        val controller = CategoryController(
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            ProviderCatalogRepository(ProviderRegistry(listOf(provider))),
            { provider.descriptor.id },
            { provider.descriptor.supportedTypes },
            { ContentType.ANIME },
        )
        controller.beginSession()
        advanceUntilIdle()
        assertFalse(controller.state.value.filterOptions?.targets?.contains(FilterTarget.CATALOG) == true)
        assertEquals(null, controller.state.value.filterOptions)
        controller.close()
    }
}
