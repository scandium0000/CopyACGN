package com.copyacgn.ui.state

import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogFilter
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.domain.provider.FilterSelectionMode
import com.copyacgn.domain.provider.FilterTarget
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderFilterOptions
import com.copyacgn.domain.repository.CatalogRepository
import com.copyacgn.data.provider.anime.AnimeLocalSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Search state is scoped to the App navigation flow and survives temporary destination removal. */
data class SearchUiState(
    val query: String = "",
    val selectedType: ContentType? = null,
    val supportedTypes: Set<ContentType> = ContentType.entries.toSet(),
    val results: List<WorkSummary> = emptyList(),
    val nextCursor: String? = null,
    val hasSearched: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val filterOptions: ProviderFilterOptions? = null,
    val selectedFilters: Map<FilterDimension, Set<String>> = emptyMap(),
    val appliedFilters: Map<FilterDimension, Set<String>> = emptyMap(),
) {
    val hasUnappliedFilters: Boolean get() = selectedFilters != appliedFilters
    val supportsSelectedType: Boolean
        get() = selectedType == null || selectedType in supportedTypes
}

/**
 * Search state and request lifecycle are isolated from the main catalog/detail controller.
 * Merely opening the screen never starts a network request.
 */
class SearchController(
    private val scope: CoroutineScope,
    private val catalogRepository: CatalogRepository,
    private val currentProviderId: () -> ProviderId,
    private val supportedTypes: () -> Set<ContentType>,
    private val initialSelectedType: () -> ContentType?,
    private val localAnimeCandidates: () -> List<WorkSummary> = { emptyList() },
) {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var requestGeneration = 0L

    fun beginSession() {
        cancelPendingSearch()
        val supported = supportedTypes()
        _state.value = SearchUiState(
            selectedType = initialSelectedType()?.takeIf { it in supported },
            supportedTypes = supported,
        )
    }

    fun endSession() {
        cancelPendingSearch()
        val supported = supportedTypes()
        _state.value = SearchUiState(
            selectedType = initialSelectedType()?.takeIf { it in supported },
            supportedTypes = supported,
        )
    }

    /** Cancels outstanding work when the owning App scope is disposed. */
    fun close() {
        cancelPendingSearch()
        _state.update { it.copy(isLoading = false, isLoadingMore = false) }
    }

    fun updateQuery(query: String) {
        cancelPendingSearch()
        _state.update {
            it.copy(
                query = query,
                results = emptyList(),
                nextCursor = null,
                hasSearched = false,
                isLoading = false,
                isLoadingMore = false,
                errorMessage = null,
                selectedFilters = emptyMap(),
                appliedFilters = emptyMap(),
            )
        }
    }

    fun selectType(type: ContentType?) {
        if (type != null && type !in _state.value.supportedTypes) return
        if (_state.value.selectedType == type) return
        cancelPendingSearch()
        _state.update {
            it.copy(
                selectedType = type,
                results = emptyList(),
                nextCursor = null,
                hasSearched = false,
                isLoading = false,
                isLoadingMore = false,
                errorMessage = null,
                filterOptions = null,
                selectedFilters = emptyMap(),
                appliedFilters = emptyMap(),
            )
        }
        if (_state.value.query.isNotBlank()) submitSearch()
    }

    fun toggleFilter(dimension: FilterDimension, value: String) {
        val current = _state.value
        val group = current.filterOptions?.groups?.firstOrNull { it.dimension == dimension } ?: return
        if (group.options.none { it.value == value }) return
        val selected = current.selectedFilters[dimension].orEmpty()
        val next = when (group.selectionMode) {
            FilterSelectionMode.SINGLE -> if (value in selected) emptySet() else setOf(value)
            FilterSelectionMode.MULTI -> if (value in selected) selected - value else selected + value
        }
        _state.update {
            it.copy(selectedFilters = it.selectedFilters.toMutableMap().apply {
                group.mutuallyExclusiveDimensions.forEach(::remove)
                if (next.isEmpty()) remove(dimension) else put(dimension, next)
            })
        }
    }

    fun applyFilters() = submitSearch()

    fun submitSearch() {
        load(reset = true)
    }

    fun loadMore() {
        val current = _state.value
        if (current.isLoading || current.isLoadingMore || current.nextCursor == null || current.hasUnappliedFilters) return
        load(reset = false)
    }

    private fun load(reset: Boolean) {
        val snapshot = _state.value
        val query = snapshot.query.trim()
        if (query.isEmpty()) return

        if (!snapshot.supportsSelectedType) {
            cancelPendingSearch()
            _state.update {
                it.copy(
                    hasSearched = true,
                    results = emptyList(),
                    nextCursor = null,
                    isLoading = false,
                    isLoadingMore = false,
                    errorMessage = null,
                )
            }
            return
        }

        val cursor = if (reset) null else snapshot.nextCursor ?: return
        val generation = ++requestGeneration
        searchJob?.cancel()
        searchJob = scope.launch {
            _state.update {
                it.copy(
                    hasSearched = true,
                    isLoading = reset,
                    isLoadingMore = !reset,
                    errorMessage = null,
                )
            }

            try {
                val providerId = currentProviderId()
                val effectiveType = snapshot.selectedType ?: supportedTypes().singleOrNull()
                val options = if (reset && snapshot.filterOptions == null && effectiveType != null) {
                    try {
                        catalogRepository.filterOptions(providerId, effectiveType)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        null
                    }
                } else snapshot.filterOptions
                val searchableOptions = options?.takeIf {
                    it.providerId == providerId && it.contentType == effectiveType && FilterTarget.SEARCH in it.targets
                }
                val searchFilters = if (searchableOptions != null) {
                    if (reset) snapshot.selectedFilters else snapshot.appliedFilters
                } else emptyMap()
                val page = catalogRepository.search(
                    providerId = providerId,
                    query = query,
                    request = PageRequest(
                        limit = PAGE_SIZE,
                        cursor = cursor,
                        type = effectiveType,
                        filters = CatalogFilter(
                            providerId = providerId,
                            contentType = effectiveType,
                            selected = searchFilters,
                        ),
                    ),
                )
                val localAnimeMatches = if (reset && (effectiveType == ContentType.ANIME || effectiveType == null) && searchFilters.isEmpty()) {
                    AnimeLocalSearch.match(query, localAnimeCandidates(), PAGE_SIZE)
                } else emptyList()
                val mergedPageItems = (page.items + localAnimeMatches).distinctBy { it.id }.take(PAGE_SIZE)

                if (generation == requestGeneration) {
                    _state.update { current ->
                        val combined = if (reset) mergedPageItems else current.results + page.items
                        current.copy(
                            results = combined.distinctBy { it.id },
                            nextCursor = page.nextCursor,
                            isLoading = false,
                            isLoadingMore = false,
                            errorMessage = null,
                            filterOptions = searchableOptions,
                            selectedFilters = if (searchableOptions != null) current.selectedFilters else emptyMap(),
                            appliedFilters = if (reset) searchFilters else current.appliedFilters,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (generation == requestGeneration) {
                    val isAnimeNoMatch = (snapshot.selectedType == ContentType.ANIME ||
                        (snapshot.selectedType == null && ContentType.ANIME in supportedTypes())) &&
                        failure is ProviderException && failure.reason == ProviderException.Reason.NOT_FOUND
                    if (isAnimeNoMatch) {
                        _state.update {
                            it.copy(
                                results = AnimeLocalSearch.match(query, localAnimeCandidates(), PAGE_SIZE),
                                nextCursor = null,
                                isLoading = false,
                                isLoadingMore = false,
                                errorMessage = null,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                isLoadingMore = false,
                                errorMessage = failure.toSearchMessage(),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun cancelPendingSearch() {
        requestGeneration++
        searchJob?.cancel()
        searchJob = null
    }

    private fun Throwable.toSearchMessage(): String = when (this) {
        is ProviderException -> when (reason) {
            ProviderException.Reason.NOT_FOUND -> "没有找到对应作品或数据源。"
            ProviderException.Reason.INVALID_DATA -> "数据源返回的数据格式异常。"
            ProviderException.Reason.UNSUPPORTED_CAPABILITY -> "当前数据源不支持此搜索类型。"
            ProviderException.Reason.UNAVAILABLE -> "数据源暂时不可用，请稍后重试。"
            ProviderException.Reason.RATE_LIMITED -> "请求过于频繁，请稍后重试。"
            ProviderException.Reason.UNAUTHORIZED -> "数据源要求授权，当前版本不会索取账户凭据。"
            ProviderException.Reason.FORBIDDEN -> "数据源拒绝访问当前请求。"
        }
        else -> message?.takeIf { it.isNotBlank() } ?: "搜索失败，请稍后重试。"
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
