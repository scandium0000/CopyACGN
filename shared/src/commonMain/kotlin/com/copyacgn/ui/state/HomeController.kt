package com.copyacgn.ui.state

import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.repository.CatalogRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State for one independently loaded home shelf. */
data class HomeShelfUiState(
    val items: List<WorkSummary> = emptyList(),
    val nextCursor: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    /** Cursors already requested in this shelf session, used to detect pagination cycles. */
    val requestedCursors: Set<String> = emptySet(),
) {
    val hasMore: Boolean get() = nextCursor != null
}

/** Home data is isolated by content type; a failed source cannot hide healthy shelves. */
data class HomeUiState(
    val providerId: ProviderId? = null,
    val supportedTypes: Set<ContentType> = emptySet(),
    val shelves: Map<ContentType, HomeShelfUiState> = emptyMap(),
) {
    val isBusy: Boolean get() = shelves.values.any { it.isLoading || it.isLoadingMore }
    val isRefreshing: Boolean get() = shelves.values.any { it.isLoading && it.items.isNotEmpty() }
}

class HomeController(
    private val scope: CoroutineScope,
    private val catalogRepository: CatalogRepository,
    private val currentProviderId: () -> ProviderId,
    private val supportedTypes: () -> Set<ContentType>,
) {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val jobs = mutableMapOf<ContentType, Job>()
    private val generations = mutableMapOf<ContentType, Long>()

    /** Starts one first-page request per supported type when the active Provider changes. */
    fun beginSession() {
        val providerId = currentProviderId()
        val supported = supportedTypes()
        val current = _state.value
        if (current.providerId == providerId && current.supportedTypes == supported) return

        cancelAllRequests()
        _state.value = HomeUiState(
            providerId = providerId,
            supportedTypes = supported,
            shelves = supported.associateWith { HomeShelfUiState() },
        )
        supported.forEach { load(it, reset = true, providerSnapshot = providerId) }
    }

    /** Refreshes every shelf independently. */
    fun refresh() {
        val providerId = currentProviderId()
        val types = supportedTypes()
        val current = _state.value
        if (current.providerId != providerId || current.supportedTypes != types) {
            beginSession()
            return
        }
        types.forEach { load(it, reset = true, providerSnapshot = providerId) }
    }

    fun refresh(type: ContentType) {
        val providerId = currentProviderId()
        if (_state.value.providerId != providerId || type !in supportedTypes()) {
            beginSession()
            return
        }
        load(type, reset = true, providerSnapshot = providerId)
    }

    fun retry(type: ContentType) {
        val shelf = _state.value.shelves[type] ?: return
        if (shelf.isLoading || shelf.isLoadingMore) return
        if (shelf.items.isNotEmpty() && shelf.nextCursor != null) {
            load(type, reset = false)
        } else {
            load(type, reset = true)
        }
    }

    fun loadMore(type: ContentType) {
        val shelf = _state.value.shelves[type] ?: return
        if (shelf.isLoading || shelf.isLoadingMore || shelf.errorMessage != null || shelf.nextCursor == null) return
        load(type, reset = false)
    }

    fun close() {
        cancelAllRequests()
        _state.update { current ->
            current.copy(
                shelves = current.shelves.mapValues { (_, shelf) ->
                    shelf.copy(isLoading = false, isLoadingMore = false)
                },
            )
        }
    }

    private fun load(
        type: ContentType,
        reset: Boolean,
        providerSnapshot: ProviderId = currentProviderId(),
    ) {
        val current = _state.value
        if (type !in current.supportedTypes && current.supportedTypes.isNotEmpty()) return
        val shelfSnapshot = current.shelves[type] ?: HomeShelfUiState()
        val cursor = if (reset) null else shelfSnapshot.nextCursor ?: return
        val generation = (generations[type] ?: 0L) + 1L
        generations[type] = generation
        jobs[type]?.cancel()

        updateShelf(type) {
            it.copy(
                isLoading = reset,
                isLoadingMore = !reset,
                errorMessage = null,
                nextCursor = if (reset) null else it.nextCursor,
                requestedCursors = if (reset) emptySet() else it.requestedCursors + listOfNotNull(cursor),
            )
        }

        jobs[type] = scope.launch {
            try {
                val page = catalogRepository.catalog(
                    providerSnapshot,
                    PageRequest(limit = PAGE_SIZE, cursor = cursor, type = type),
                )
                if (!isCurrent(type, generation, providerSnapshot)) return@launch

                val pageItems = page.items.filter { it.type == type }
                updateShelf(type) { shelf ->
                    val merged = if (reset) pageItems else shelf.items + pageItems
                    val repeatedCursor = page.nextCursor != null && page.nextCursor in shelf.requestedCursors
                    shelf.copy(
                        items = merged.distinctBy { it.id },
                        // Stop when the source returns an empty page or loops to a cursor already used.
                        nextCursor = page.nextCursor.takeIf { pageItems.isNotEmpty() && !repeatedCursor },
                        isLoading = false,
                        isLoadingMore = false,
                        errorMessage = if (repeatedCursor) {
                            "数据源返回了重复分页游标，已停止自动加载；请刷新目录或切换数据源。"
                        } else null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (isCurrent(type, generation, providerSnapshot)) {
                    updateShelf(type) {
                        it.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            errorMessage = failure.toHomeMessage(),
                        )
                    }
                }
            }
        }
    }

    private fun isCurrent(type: ContentType, generation: Long, providerId: ProviderId): Boolean =
        generations[type] == generation &&
            _state.value.providerId == providerId &&
            currentProviderId() == providerId &&
            type in _state.value.supportedTypes

    private fun updateShelf(type: ContentType, transform: (HomeShelfUiState) -> HomeShelfUiState) {
        _state.update { current ->
            val shelf = current.shelves[type] ?: HomeShelfUiState()
            current.copy(shelves = current.shelves + (type to transform(shelf)))
        }
    }

    private fun cancelAllRequests() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        ContentType.entries.forEach { type ->
            generations[type] = (generations[type] ?: 0L) + 1L
        }
    }

    private fun Throwable.toHomeMessage(): String = when (this) {
        is ProviderException -> when (reason) {
            ProviderException.Reason.NOT_FOUND -> "当前目录没有找到作品。"
            ProviderException.Reason.INVALID_DATA -> "数据源返回的数据格式异常。"
            ProviderException.Reason.UNSUPPORTED_CAPABILITY -> message ?: "当前数据源不支持此内容类型。"
            ProviderException.Reason.UNAVAILABLE -> "数据源暂时不可用，请稍后重试。"
            ProviderException.Reason.RATE_LIMITED -> "请求过于频繁，请稍后重试。"
            ProviderException.Reason.UNAUTHORIZED -> "该内容需要授权，当前适配器不会索取账户凭据。"
            ProviderException.Reason.FORBIDDEN -> "数据源拒绝访问当前请求。"
        }
        else -> message?.takeIf(String::isNotBlank) ?: "加载失败，请重试。"
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
