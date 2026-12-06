package com.copyacgn.ui.state

import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.repository.InMemoryContentMappingRepository
import com.copyacgn.data.repository.InMemoryLibraryRepository
import com.copyacgn.data.repository.InMemoryProgressRepository
import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderRegistry
import com.copyacgn.domain.repository.CatalogRepository
import com.copyacgn.domain.repository.LibraryRepository
import com.copyacgn.domain.repository.ProgressRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
    HOME("首页"),
    CATEGORY("分类"),
    RANK("排行"),
    LIBRARY("书架"),
    PROFILE("我的"),
}

sealed interface AppDestination {
    data object Main : AppDestination
    data object Search : AppDestination
    data class Detail(val contentId: ContentId) : AppDestination
}

data class AppUiState(
    val destination: AppDestination = AppDestination.Main,
    val selectedTab: AppTab = AppTab.HOME,
    val selectedType: ContentType? = null,
    val catalog: List<WorkSummary> = emptyList(),
    val detail: WorkDetail? = null,
    val library: List<LibraryEntry> = emptyList(),
    val progress: Map<ContentId, ReadingProgress> = emptyMap(),
    val query: String = "",
    val searchResults: List<WorkSummary> = emptyList(),
    val hasSearched: Boolean = false,
    val isCatalogLoading: Boolean = false,
    val isSearching: Boolean = false,
    val isDetailLoading: Boolean = false,
    val errorMessage: String? = null,
    val darkThemeOverride: Boolean? = null,
    val providerCapabilities: Set<ProviderCapability> = emptySet(),
) {
    val visibleCatalog: List<WorkSummary>
        get() = catalog.filter { selectedType == null || it.type == selectedType }

    val libraryIds: Set<ContentId>
        get() = library.mapTo(mutableSetOf()) { it.contentId }
}

class AppController(
    private val scope: CoroutineScope,
    private val providerId: ProviderId = ProviderId("mock"),
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    private val progressRepository: ProgressRepository,
    providerCapabilities: Set<ProviderCapability>,
) {
    constructor(scope: CoroutineScope) : this(
        scope = scope,
        catalogRepository = ProviderCatalogRepository(ProviderRegistry(listOf(MockProvider()))),
        libraryRepository = InMemoryLibraryRepository(),
        progressRepository = InMemoryProgressRepository(),
        providerCapabilities = MockProvider().descriptor.capabilities,
    )

    private val _state = MutableStateFlow(
        AppUiState(providerCapabilities = providerCapabilities),
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    init {
        scope.launch {
            libraryRepository.observeEntries().collect { entries ->
                _state.update { it.copy(library = entries) }
            }
        }
        scope.launch {
            progressRepository.observeAll().collect { values ->
                _state.update { current ->
                    current.copy(progress = values.associateBy { it.contentId })
                }
            }
        }
        refreshCatalog()
    }

    fun refreshCatalog() {
        if (_state.value.isCatalogLoading) return
        scope.launch {
            _state.update { it.copy(isCatalogLoading = true, errorMessage = null) }
            runCatching { catalogRepository.catalog(providerId) }
                .onSuccess { page ->
                    _state.update { it.copy(catalog = page.items, isCatalogLoading = false) }
                }
                .onFailure { error -> setError(error, isCatalogLoading = false) }
        }
    }

    fun selectTab(tab: AppTab) {
        _state.update {
            it.copy(selectedTab = tab, destination = AppDestination.Main, errorMessage = null)
        }
    }

    fun selectType(type: ContentType?) {
        _state.update { it.copy(selectedType = type) }
        if (_state.value.destination == AppDestination.Search && _state.value.query.isNotBlank()) {
            submitSearch()
        }
    }

    fun openSearch() {
        _state.update { it.copy(destination = AppDestination.Search, errorMessage = null) }
    }

    fun updateQuery(query: String) {
        _state.update {
            it.copy(
                query = query,
                searchResults = if (query.isBlank()) emptyList() else it.searchResults,
                hasSearched = if (query.isBlank()) false else it.hasSearched,
                errorMessage = null,
            )
        }
    }

    fun submitSearch() {
        val query = _state.value.query.trim()
        if (query.isEmpty() || _state.value.isSearching) return
        scope.launch {
            _state.update {
                it.copy(isSearching = true, hasSearched = true, errorMessage = null)
            }
            runCatching {
                val type = _state.value.selectedType
                catalogRepository.search(providerId, query).items
                    .filter { type == null || it.type == type }
            }.onSuccess { results ->
                _state.update {
                    it.copy(searchResults = results, isSearching = false)
                }
            }.onFailure { error -> setError(error, isSearching = false) }
        }
    }

    fun openWork(contentId: ContentId) {
        _state.update {
            it.copy(
                destination = AppDestination.Detail(contentId),
                detail = null,
                isDetailLoading = true,
                errorMessage = null,
            )
        }
        scope.launch {
            runCatching { catalogRepository.workDetail(providerId, contentId) }
                .onSuccess { detail ->
                    _state.update { it.copy(detail = detail, isDetailLoading = false) }
                }
                .onFailure { error -> setError(error, isDetailLoading = false) }
        }
    }

    fun navigateBack() {
        _state.update {
            it.copy(destination = AppDestination.Main, detail = null, errorMessage = null)
        }
    }

    fun toggleCurrentLibraryEntry() {
        val contentId = _state.value.detail?.summary?.id ?: return
        scope.launch {
            if (contentId in _state.value.libraryIds) {
                libraryRepository.remove(contentId)
            } else {
                val nextTimestamp = (_state.value.library.maxOfOrNull { it.addedAtEpochMs } ?: 0) + 1
                libraryRepository.add(LibraryEntry(contentId, addedAtEpochMs = nextTimestamp))
            }
        }
    }

    fun setPinned(contentId: ContentId, pinned: Boolean) {
        scope.launch { libraryRepository.setPinned(contentId, pinned) }
    }

    fun setDarkThemeOverride(enabled: Boolean?) {
        _state.update { it.copy(darkThemeOverride = enabled) }
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun setError(
        error: Throwable,
        isCatalogLoading: Boolean = _state.value.isCatalogLoading,
        isSearching: Boolean = _state.value.isSearching,
        isDetailLoading: Boolean = _state.value.isDetailLoading,
    ) {
        _state.update {
            it.copy(
                errorMessage = error.message ?: "操作失败，请重试。",
                isCatalogLoading = isCatalogLoading,
                isSearching = isSearching,
                isDetailLoading = isDetailLoading,
            )
        }
    }
}
