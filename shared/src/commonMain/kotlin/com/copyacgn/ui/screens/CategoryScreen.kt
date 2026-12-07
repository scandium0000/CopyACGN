package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.ui.components.ContentTypeSegmentedBar
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.ProviderFilterPanel
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.state.CategoryController
import com.copyacgn.ui.state.CategoryUiState

@Composable
fun CategoryScreen(
    state: CategoryUiState,
    providerId: ProviderId,
    controller: CategoryController,
    onOpenWork: (com.copyacgn.domain.model.WorkSummary) -> Unit,
) {
    // CategoryController is App-scoped. beginSession is idempotent for the same Provider,
    // so switching tabs does not discard the selected filters or loaded page.
    LaunchedEffect(controller, providerId) { controller.beginSession() }

    var filtersExpanded by rememberSaveable(providerId.value, state.selectedType) {
        mutableStateOf(false)
    }
    val gridState = rememberLazyGridState()
    LaunchedEffect(state.isLoading, state.isLoadingMore) {
        // A reset request (type/filter change or retry) starts from the first result row.
        // Pagination does not reset the scroll position.
        if (state.isLoading && !state.isLoadingMore) gridState.scrollToItem(0)
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 5
        }
    }

    LaunchedEffect(
        shouldLoadMore,
        state.nextCursor,
        state.isLoading,
        state.isLoadingMore,
        state.hasUnappliedFilters,
    ) {
        if (shouldLoadMore && !state.isLoading && !state.isLoadingMore &&
            state.nextCursor != null && !state.hasUnappliedFilters
        ) {
            controller.loadMore()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "发现分类",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "按题材、地区、状态和排序探索作品。分类由当前数据源提供。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        ContentTypeSegmentedBar(
            selectedType = state.selectedType,
            onSelect = controller::selectType,
            supportedTypes = state.supportedTypes,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))

        ProviderFilterPanel(
            groups = state.filterOptions?.groups.orEmpty(),
            selectedFilters = state.selectedFilters,
            onToggle = controller::toggleFilter,
            expanded = filtersExpanded,
            onExpandedChange = { filtersExpanded = it },
            hasUnappliedChanges = state.hasUnappliedFilters,
            onApply = controller::applyFilters,
            onClear = {
                state.selectedFilters.toMap().forEach { (dimension, values) ->
                    values.toList().forEach { value -> controller.toggleFilter(dimension, value) }
                }
            },
        )

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("分类结果", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "${state.results.size} 部已加载 · ${state.selectedType?.let { it.label() } ?: "全部内容"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.nextCursor != null && !state.hasUnappliedFilters && !state.isLoadingMore) {
                Text("滚动加载", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        when {
            state.isLoading && state.results.isEmpty() -> LoadingState(
                Modifier.fillMaxWidth().weight(1f),
            )
            state.errorMessage != null && state.results.isEmpty() -> Column(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                ErrorBanner(state.errorMessage, controller::retry)
            }
            state.results.isEmpty() -> EmptyState(
                title = "这个分类暂时没有作品",
                subtitle = if (state.hasUnappliedFilters) "应用筛选条件后查看结果，或清空筛选重新浏览。" else "更换题材或内容类型后再试。",
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 94.dp),
                state = gridState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.errorMessage != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ErrorBanner(state.errorMessage, controller::retry)
                    }
                }
                items(state.results, key = { it.id.value }) { work ->
                    WorkCard(work = work, onClick = { onOpenWork(work) })
                }
                if (state.isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().height(64.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            LoadingState(Modifier.fillMaxSize())
                        }
                    }
                } else if (state.nextCursor != null && !state.hasUnappliedFilters) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Button(
                            onClick = controller::loadMore,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        ) { Text("加载更多") }
                    }
                }
            }
        }
    }
}

private fun ContentType.label(): String = when (this) {
    ContentType.MANGA -> "漫画"
    ContentType.LIGHT_NOVEL -> "轻小说"
    ContentType.ANIME -> "动漫"
}
