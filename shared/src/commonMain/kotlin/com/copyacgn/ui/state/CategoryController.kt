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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Catalog browsing state, separated from search query state. */
data class CategoryUiState(
    val selectedType: ContentType? = null,
    val supportedTypes: Set<ContentType> = ContentType.entries.toSet(),
    val filterOptions: ProviderFilterOptions? = null,
    val selectedFilters: Map<FilterDimension, Set<String>> = emptyMap(),
    val appliedFilters: Map<FilterDimension, Set<String>> = emptyMap(),
    val results: List<WorkSummary> = emptyList(),
    val nextCursor: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
) {
    val hasUnappliedFilters: Boolean get() = selectedFilters != appliedFilters
}

/** Loads only filters declared for catalog operations by the active Provider. */
class CategoryController(
    private val scope: CoroutineScope,
    private val catalogRepository: CatalogRepository,
    private val currentProviderId: () -> ProviderId,
    private val supportedTypes: () -> Set<ContentType>,
    private val initialSelectedType: () -> ContentType?,
) {
    private val _state = MutableStateFlow(CategoryUiState())
    val state: StateFlow<CategoryUiState> = _state.asStateFlow()
    private var requestJob: Job? = null
    private var generation = 0L
    private var sessionProviderId: ProviderId? = null

    /**
     * Idempotent across tab restoration. On first entry, default to manga when available,
     * matching Copycopy's category-first experience; fall back to the Provider's first
     * supported type for single-branch or future Providers.
     */
    fun beginSession() {
        val providerId = currentProviderId()
        if (sessionProviderId == providerId) return
        sessionProviderId = providerId
        cancelRequest()
        val supported = supportedTypes()
        val preferred = initialSelectedType()?.takeIf { it in supported }
            ?: ContentType.entries.firstOrNull { it in supported }
        _state.value = CategoryUiState(
            selectedType = preferred,
            supportedTypes = supported,
        )
        load(reset = true)
    }

    /** Called only when the owning App scope is disposed, not when a tab is temporarily hidden. */
    fun close() {
        cancelRequest()
        _state.update { it.copy(isLoading = false, isLoadingMore = false) }
    }

    fun selectType(type: ContentType?) {
        if (type != null && type !in supportedTypes()) return
        if (_state.value.selectedType == type) return
        cancelRequest()
        _state.update {
            it.copy(
                selectedType = type,
                filterOptions = null,
                selectedFilters = emptyMap(),
                appliedFilters = emptyMap(),
                results = emptyList(),
                nextCursor = null,
                isLoading = false,
                isLoadingMore = false,
                errorMessage = null,
            )
        }
        load(reset = true)
    }

    fun toggleFilter(dimension: FilterDimension, value: String) {
        val current = _state.value
        val group = current.filterOptions?.groups?.firstOrNull { it.dimension == dimension } ?: return
        if (group.options.none { it.value == value }) return
        val old = current.selectedFilters[dimension].orEmpty()
        val next = when (group.selectionMode) {
            FilterSelectionMode.SINGLE -> if (value in old) emptySet() else setOf(value)
            FilterSelectionMode.MULTI -> if (value in old) old - value else old + value
        }
        _state.update { currentState ->
            currentState.copy(selectedFilters = currentState.selectedFilters.toMutableMap().apply {
                group.mutuallyExclusiveDimensions.forEach(::remove)
                if (next.isEmpty()) remove(dimension) else put(dimension, next)
            })
        }
    }

    fun applyFilters() = load(reset = true)

    /** Reload the current category from its first page without discarding selected filters. */
    fun refresh() = load(reset = true)

    fun retry() = load(reset = _state.value.results.isEmpty() || _state.value.hasUnappliedFilters)

    fun loadMore() {
        val state = _state.value
        if (state.isLoading || state.isLoadingMore || state.nextCursor == null || state.hasUnappliedFilters) return
        load(reset = false)
    }

    private fun load(reset: Boolean) {
        val snapshot = _state.value
        val cursor = if (reset) null else snapshot.nextCursor ?: return
        val generationId = ++generation
        requestJob?.cancel()
        requestJob = scope.launch {
            _state.update {
                it.copy(isLoading = reset, isLoadingMore = !reset, errorMessage = null)
            }
            try {
                val providerId = currentProviderId()
                val effectiveType = snapshot.selectedType ?: snapshot.supportedTypes.singleOrNull()
                val queriedOptions = if (reset && snapshot.filterOptions == null && effectiveType != null) {
                    try {
                        catalogRepository.filterOptions(providerId, effectiveType)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        null
                    }
                } else snapshot.filterOptions
                val catalogOptions = queriedOptions?.takeIf {
                    it.providerId == providerId && it.contentType == effectiveType && FilterTarget.CATALOG in it.targets
                }
                val filters = if (catalogOptions != null) {
                    if (reset) snapshot.selectedFilters else snapshot.appliedFilters
                } else emptyMap()
                val page = catalogRepository.catalog(
                    providerId,
                    PageRequest(
                        limit = PAGE_SIZE,
                        cursor = cursor,
                        type = effectiveType,
                        filters = CatalogFilter(
                            providerId = providerId,
                            contentType = effectiveType,
                            selected = filters,
                        ),
                    ),
                )
                if (generationId == generation) {
                    _state.update { current ->
                        val merged = if (reset) page.items else current.results + page.items
                        current.copy(
                            results = merged.distinctBy { it.id },
                            nextCursor = page.nextCursor,
                            filterOptions = catalogOptions,
                            selectedFilters = if (catalogOptions != null) current.selectedFilters else emptyMap(),
                            appliedFilters = if (reset) filters else current.appliedFilters,
                            isLoading = false,
                            isLoadingMore = false,
                            errorMessage = null,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (generationId == generation) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            errorMessage = failure.toCategoryMessage(),
                        )
                    }
                }
            }
        }
    }

    private fun cancelRequest() {
        generation++
        requestJob?.cancel()
        requestJob = null
    }

    private fun Throwable.toCategoryMessage(): String = when (this) {
        is ProviderException -> when (reason) {
            ProviderException.Reason.NOT_FOUND -> "当前目录没有对应数据。"
            ProviderException.Reason.INVALID_DATA -> "数据源返回的数据格式异常。"
            ProviderException.Reason.UNSUPPORTED_CAPABILITY -> message ?: "当前数据源不支持此筛选条件。"
            ProviderException.Reason.UNAVAILABLE -> "数据源暂时不可用，请稍后重试。"
            ProviderException.Reason.RATE_LIMITED -> "请求过于频繁，请稍后重试。"
            ProviderException.Reason.UNAUTHORIZED -> "数据源要求授权，当前版本不会索取账户凭据。"
            ProviderException.Reason.FORBIDDEN -> "数据源拒绝访问当前请求。"
        }
        else -> message?.takeIf { it.isNotBlank() } ?: "目录加载失败，请稍后重试。"
    }

    private companion object { const val PAGE_SIZE = 24 }
}
