package com.copyacgn.domain.provider

import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId

/** Filter groups are source-owned. A value from one Provider must never be reused by another. */
enum class FilterDimension { GENRE, META_TAG, REGION, STATUS, FORMAT, SORT }
enum class FilterSelectionMode { SINGLE, MULTI }
enum class FilterTarget { CATALOG, SEARCH }

data class FilterOption(
    val value: String,
    val label: String,
    val count: Int? = null,
) {
    init {
        require(value.isNotBlank()) { "Filter option value must not be blank." }
        require(label.isNotBlank()) { "Filter option label must not be blank." }
        require(count == null || count >= 0) { "Filter option count must not be negative." }
    }
}

data class FilterGroup(
    val dimension: FilterDimension,
    val label: String,
    val selectionMode: FilterSelectionMode,
    val options: List<FilterOption>,
    /** Dimensions that share a single upstream parameter and therefore cannot be active together. */
    val mutuallyExclusiveDimensions: Set<FilterDimension> = emptySet(),
) {
    init {
        require(label.isNotBlank()) { "Filter group label must not be blank." }
        require(options.map { it.value }.distinct().size == options.size) {
            "Filter option values must be unique within a group."
        }
        require(dimension !in mutuallyExclusiveDimensions) {
            "A filter group cannot exclude its own dimension."
        }
    }
}

data class ProviderFilterOptions(
    val providerId: ProviderId,
    val contentType: ContentType,
    val groups: List<FilterGroup>,
    val targets: Set<FilterTarget> = setOf(FilterTarget.CATALOG, FilterTarget.SEARCH),
) {
    init {
        require(groups.map { it.dimension }.distinct().size == groups.size) {
            "Filter dimensions must be unique within a Provider response."
        }
    }
}

/** Selection carries its Provider and content-type origin to prevent cross-source filter leakage. */
data class CatalogFilter(
    val providerId: ProviderId? = null,
    val contentType: ContentType? = null,
    val selected: Map<FilterDimension, Set<String>> = emptyMap(),
) {
    init {
        require(selected.values.flatten().none { it.isBlank() }) {
            "Selected filter values must not be blank."
        }
    }

    fun values(dimension: FilterDimension): Set<String> = selected[dimension].orEmpty()

    fun isEmpty(): Boolean = selected.values.all { it.isEmpty() }

    companion object {
        fun empty(providerId: ProviderId, contentType: ContentType?) =
            CatalogFilter(providerId = providerId, contentType = contentType)
    }
}

interface FilterOptionsProvider : Provider {
    suspend fun filterOptions(contentType: ContentType): ProviderFilterOptions
}
