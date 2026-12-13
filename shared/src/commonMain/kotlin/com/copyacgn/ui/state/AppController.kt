package com.copyacgn.ui.state

import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.repository.*
import com.copyacgn.domain.model.*
import com.copyacgn.domain.provider.*
import com.copyacgn.domain.repository.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.ExperimentalTime

enum class AppTab(val label: String) { HOME("首页"), CATEGORY("分类"), RANK("排行"), LIBRARY("收藏"), PROFILE("我的") }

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
    val browseHistory: List<BrowseHistoryEntry> = emptyList(),
    val progress: Map<ContentId, ReadingProgress> = emptyMap(),
    val downloadTasks: List<DownloadTask> = emptyList(),
    val query: String = "",
    val searchResults: List<WorkSummary> = emptyList(),
    val hasSearched: Boolean = false,
    val isCatalogLoading: Boolean = false,
    val isSearching: Boolean = false,
    val isDetailLoading: Boolean = false,
    val errorMessage: String? = null,
    val darkThemeOverride: Boolean? = null,
    val availableProviders: List<ProviderDescriptor> = emptyList(),
    val currentProviderId: ProviderId = ProviderId("mock"),
    val providerDisplayName: String = "CopyACGN Offline Fixtures",
    val providerCapabilities: Set<ProviderCapability> = emptySet(),
    val providerSupportedTypes: Set<ContentType> = ContentType.entries.toSet(),
) {
    val visibleCatalog get() = catalog.filter { selectedType == null || it.type == selectedType }
    val supportsSelectedType get() = selectedType == null || selectedType in providerSupportedTypes
    val libraryIds get() = library.mapTo(mutableSetOf()) { it.contentId }
}

class AppController(
    private val scope: CoroutineScope,
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    private val progressRepository: ProgressRepository,
    private val providerRegistry: ProviderRegistry,
    initialProviderId: ProviderId,
    private val autoLoadCatalog: Boolean = true,
    private val browseHistoryRepository: BrowseHistoryRepository = InMemoryBrowseHistoryRepository(),
    private val downloadTaskRepository: DownloadTaskRepository? = null,
) {
    constructor(scope: CoroutineScope) : this(scope, listOf(MockProvider()), autoLoadCatalog = true)

    constructor(
        scope: CoroutineScope,
        providers: List<Provider>,
        autoLoadCatalog: Boolean = true,
        libraryRepository: LibraryRepository = InMemoryLibraryRepository(),
        progressRepository: ProgressRepository = InMemoryProgressRepository(),
        browseHistoryRepository: BrowseHistoryRepository = InMemoryBrowseHistoryRepository(),
        downloadTaskRepository: DownloadTaskRepository? = null,
    ) : this(
        scope,
        ProviderCatalogRepository(ProviderRegistry(providers)),
        libraryRepository,
        progressRepository,
        ProviderRegistry(providers),
        providers.first().descriptor.id,
        autoLoadCatalog,
        browseHistoryRepository,
        downloadTaskRepository,
    )

    private val initialDescriptor = providerRegistry.get(initialProviderId).descriptor
    private val _state = MutableStateFlow(
        AppUiState(
            availableProviders = providerRegistry.descriptors(),
            currentProviderId = initialDescriptor.id,
            providerDisplayName = initialDescriptor.displayName,
            providerCapabilities = initialDescriptor.capabilities,
            providerSupportedTypes = initialDescriptor.supportedTypes,
        ),
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()
    val readingContentRepository: ReadingContentRepository = ProviderReadingContentRepository(providerRegistry)

    /** Creates a reader session bound to the provider that opened the current detail route. */
    fun newReaderController(
        readerScope: CoroutineScope,
        contentId: ContentId,
        preferencesRepository: ReaderPreferencesRepository,
    ): ReaderController = ReaderController(
        parentScope = readerScope,
        providerId = _state.value.currentProviderId,
        contentId = contentId,
        contentRepository = readingContentRepository,
        progressRepository = progressRepository,
        preferencesRepository = preferencesRepository,
    )

    private var catalogJob: Job? = null
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var catalogGeneration = 0L
    private var catalogRequestedProviderId: ProviderId? = null
    private var searchGeneration = 0L
    private var detailGeneration = 0L

    init {
        scope.launch {
            libraryRepository.observeEntries().collect { entries ->
                _state.update { it.copy(library = entries) }
            }
        }
        scope.launch {
            progressRepository.observeAll().collect { values ->
                _state.update { it.copy(progress = values.associateBy { progress -> progress.contentId }) }
            }
        }
        scope.launch {
            browseHistoryRepository.observeEntries().collect { entries ->
                _state.update { it.copy(browseHistory = entries) }
            }
        }
        downloadTaskRepository?.let { repository ->
            scope.launch {
                repository.observeTasks().collect { tasks ->
                    _state.update { it.copy(downloadTasks = tasks) }
                }
            }
        }
        if (autoLoadCatalog) refreshCatalog()
    }

    /** Loads the legacy mixed catalog at most once per Provider unless explicitly refreshed. */
    fun ensureCatalogLoaded() {
        val providerId = _state.value.currentProviderId
        if (catalogRequestedProviderId == providerId || _state.value.isCatalogLoading) return
        refreshCatalog()
    }

    /** Explicit refresh always starts a new request, including after a previous failure. */
    fun refreshCatalog() {
        val generation = ++catalogGeneration
        val providerId = _state.value.currentProviderId
        catalogRequestedProviderId = providerId
        catalogJob?.cancel()
        catalogJob = scope.launch {
            _state.update { it.copy(isCatalogLoading = true, errorMessage = null) }
            runCatching { catalogRepository.catalog(providerId) }
                .onSuccess { page ->
                    if (generation == catalogGeneration) {
                        _state.update { it.copy(catalog = page.items, isCatalogLoading = false) }
                    }
                }
                .onFailure { error ->
                    if (error !is CancellationException && generation == catalogGeneration) {
                        setError(error) { it.copy(isCatalogLoading = false) }
                    }
                }
        }
    }

    fun selectProvider(providerId: ProviderId) {
        if (providerId == _state.value.currentProviderId) return
        val descriptor = providerRegistry.get(providerId).descriptor
        invalidateContentRequests()
        _state.update {
            it.copy(
                destination = AppDestination.Main,
                selectedTab = AppTab.HOME,
                catalog = emptyList(),
                detail = null,
                selectedType = it.selectedType?.takeIf { selectedType -> selectedType in descriptor.supportedTypes },
                query = "",
                searchResults = emptyList(),
                hasSearched = false,
                isCatalogLoading = false,
                isSearching = false,
                isDetailLoading = false,
                errorMessage = null,
                currentProviderId = descriptor.id,
                providerDisplayName = descriptor.displayName,
                providerCapabilities = descriptor.capabilities,
                providerSupportedTypes = descriptor.supportedTypes,
            )
        }
        catalogRequestedProviderId = null
        if (autoLoadCatalog) refreshCatalog()
    }

    fun selectTab(tab: AppTab) {
        _state.update { it.copy(selectedTab = tab, destination = AppDestination.Main, errorMessage = null) }
    }

    fun selectType(type: ContentType?) {
        _state.update { it.copy(selectedType = type) }
        if (_state.value.destination == AppDestination.Search && _state.value.query.isNotBlank()) submitSearch()
    }

    /** Creates a home controller with independent catalog requests for each content type. */
    fun newHomeController(homeScope: CoroutineScope): HomeController = HomeController(
        scope = homeScope,
        catalogRepository = catalogRepository,
        currentProviderId = { _state.value.currentProviderId },
        supportedTypes = { _state.value.providerSupportedTypes },
    )

    /** Creates a search controller bound to the currently selected Provider. */
    fun newSearchController(
        searchScope: CoroutineScope,
        localAnimeCandidates: () -> List<WorkSummary> = { emptyList() },
    ): SearchController = SearchController(
        scope = searchScope,
        catalogRepository = catalogRepository,
        currentProviderId = { _state.value.currentProviderId },
        supportedTypes = { _state.value.providerSupportedTypes },
        initialSelectedType = { _state.value.selectedType },
        localAnimeCandidates = localAnimeCandidates,
    )

    /** Creates an independent category controller bound to the currently selected Provider. */
    fun newCategoryController(categoryScope: CoroutineScope): CategoryController = CategoryController(
        scope = categoryScope,
        catalogRepository = catalogRepository,
        currentProviderId = { _state.value.currentProviderId },
        supportedTypes = { _state.value.providerSupportedTypes },
        initialSelectedType = { _state.value.selectedType },
    )

    fun openSearch() {
        _state.update { it.copy(destination = AppDestination.Search, errorMessage = null) }
    }

    fun updateQuery(query: String) {
        searchJob?.cancel()
        searchGeneration++
        _state.update {
            it.copy(
                query = query,
                searchResults = emptyList(),
                hasSearched = false,
                isSearching = false,
                errorMessage = null,
            )
        }
    }

    fun submitSearch() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        if (!_state.value.supportsSelectedType) {
            searchJob?.cancel()
            searchGeneration++
            _state.update {
                it.copy(searchResults = emptyList(), hasSearched = true, isSearching = false, errorMessage = null)
            }
            return
        }
        val generation = ++searchGeneration
        val providerId = _state.value.currentProviderId
        val type = _state.value.selectedType
        searchJob?.cancel()
        searchJob = scope.launch {
            _state.update { it.copy(isSearching = true, hasSearched = true, errorMessage = null) }
            runCatching {
                catalogRepository.search(providerId, query, PageRequest(type = type)).items
                    .filter { type == null || it.type == type }
            }
                .onSuccess { results ->
                    if (generation == searchGeneration) {
                        _state.update { it.copy(searchResults = results, isSearching = false) }
                    }
                }
                .onFailure { error ->
                    if (error !is CancellationException && generation == searchGeneration) {
                        setError(error) { it.copy(isSearching = false) }
                    }
                }
        }
    }

    @OptIn(ExperimentalTime::class)
    fun openWork(contentId: ContentId) {
        val generation = ++detailGeneration
        val providerId = _state.value.currentProviderId
        detailJob?.cancel()
        _state.update {
            it.copy(
                destination = AppDestination.Detail(contentId),
                detail = null,
                isDetailLoading = true,
                errorMessage = null,
            )
        }
        detailJob = scope.launch {
            val downloadedTasks = try {
                downloadTaskRepository?.observeTasks()?.first().orEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                emptyList()
            }
            val localDetail = OfflineDetailMerger.fromDownloads(contentId, downloadedTasks)
            if (generation == detailGeneration && localDetail != null) {
                // Show the local index immediately; network details can enrich it afterwards.
                _state.update { it.copy(detail = localDetail, isDetailLoading = true, errorMessage = null) }
            }
            runCatching { catalogRepository.workDetail(providerId, contentId) }
                .onSuccess { remoteDetail ->
                    if (generation == detailGeneration) {
                        val detail = OfflineDetailMerger.merge(remoteDetail, downloadedTasks)
                        _state.update { it.copy(detail = detail, isDetailLoading = false, errorMessage = null) }
                        browseHistoryRepository.record(
                            BrowseHistoryEntry(detail.summary, kotlin.time.Clock.System.now().toEpochMilliseconds()),
                        )
                    }
                }
                .onFailure { error ->
                    if (error !is CancellationException && generation == detailGeneration) {
                        if (localDetail != null) {
                            _state.update { it.copy(detail = localDetail, isDetailLoading = false, errorMessage = null) }
                            browseHistoryRepository.record(
                                BrowseHistoryEntry(localDetail.summary, kotlin.time.Clock.System.now().toEpochMilliseconds()),
                            )
                        } else {
                            setError(error) { it.copy(isDetailLoading = false) }
                        }
                    }
                }
        }
    }

    fun navigateBack() {
        detailGeneration++
        searchGeneration++
        detailJob?.cancel()
        searchJob?.cancel()
        _state.update {
            it.copy(
                destination = AppDestination.Main,
                detail = null,
                isDetailLoading = false,
                isSearching = false,
                errorMessage = null,
            )
        }
    }

    fun toggleCurrentLibraryEntry() {
        val summary = _state.value.detail?.summary ?: return
        val contentId = summary.id
        scope.launch {
            if (contentId in _state.value.libraryIds) {
                libraryRepository.remove(contentId)
            } else {
                libraryRepository.add(
                    LibraryEntry(
                        contentId,
                        addedAtEpochMs = (_state.value.library.maxOfOrNull { it.addedAtEpochMs } ?: 0) + 1,
                        summary = summary,
                    ),
                )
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

    private fun invalidateContentRequests() {
        catalogGeneration++
        searchGeneration++
        detailGeneration++
        catalogJob?.cancel()
        searchJob?.cancel()
        detailJob?.cancel()
    }

    private fun setError(error: Throwable, updateLoading: (AppUiState) -> AppUiState) {
        _state.update { updateLoading(it).copy(errorMessage = error.friendlyMessage()) }
    }

    private fun Throwable.friendlyMessage(): String {
        if (this is ProviderException) return when (reason) {
            ProviderException.Reason.NOT_FOUND -> "没有找到对应作品或数据源。"
            ProviderException.Reason.INVALID_DATA -> "云端数据格式异常，请稍后重试。"
            ProviderException.Reason.UNSUPPORTED_CAPABILITY -> "当前数据源暂不支持此功能。"
            ProviderException.Reason.UNAVAILABLE -> "云端暂不可用，请稍后重试或切换数据源。"
            ProviderException.Reason.RATE_LIMITED -> "请求过于频繁，请稍后重试。"
            ProviderException.Reason.UNAUTHORIZED -> "该内容需要授权；当前适配器不会索取账户凭据。"
            ProviderException.Reason.FORBIDDEN -> "数据源拒绝访问当前请求。"
        }
        return message?.takeIf { it.isNotBlank() } ?: "操作失败，请重试。"
    }
}
