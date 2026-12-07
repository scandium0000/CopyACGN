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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.ui.components.ContentTypeSegmentedBar
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.ProviderFilterPanel
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.state.SearchUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onLoadMore: () -> Unit,
    onSelectType: (ContentType?) -> Unit,
    onToggleFilter: (FilterDimension, String) -> Unit,
    onApplyFilters: () -> Unit,
    onOpenWork: (WorkSummary) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var filtersExpanded by rememberSaveable(state.selectedType) { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    LaunchedEffect(state.isLoading, state.isLoadingMore) {
        // Keep pagination in place, but bring a fresh query/filter result set to the top.
        if (state.isLoading && !state.isLoadingMore) gridState.scrollToItem(0)
    }
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 6
        }
    }
    LaunchedEffect(shouldLoadMore, state.nextCursor, state.isLoading, state.isLoadingMore, state.hasUnappliedFilters) {
        if (shouldLoadMore && state.nextCursor != null && !state.isLoading &&
            !state.isLoadingMore && !state.hasUnappliedFilters
        ) {
            onLoadMore()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("搜索作品", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            when (state.selectedType) {
                                ContentType.MANGA -> "搜索漫画名或作者…"
                                ContentType.LIGHT_NOVEL -> "搜索轻小说书名或作者…"
                                ContentType.ANIME -> "搜索动漫名称或关键词…"
                                null -> "搜索标题、作者或关键词…"
                            },
                        )
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清空搜索")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboard?.hide()
                            onSearch()
                        },
                    ),
                )
                IconButton(
                    onClick = {
                        keyboard?.hide()
                        onSearch()
                    },
                    enabled = state.query.isNotBlank() && !state.isLoading,
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = "开始搜索")
                }
            }

            ContentTypeSegmentedBar(
                selectedType = state.selectedType,
                onSelect = onSelectType,
                supportedTypes = state.supportedTypes,
                includeAll = true,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            ProviderFilterPanel(
                groups = state.filterOptions?.groups.orEmpty(),
                selectedFilters = state.selectedFilters,
                onToggle = onToggleFilter,
                expanded = filtersExpanded,
                onExpandedChange = { filtersExpanded = it },
                hasUnappliedChanges = state.hasUnappliedFilters,
                onApply = onApplyFilters,
                onClear = {
                    state.selectedFilters.toMap().forEach { (dimension, values) ->
                        values.toList().forEach { value -> onToggleFilter(dimension, value) }
                    }
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("搜索结果", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            !state.hasSearched -> "输入关键词，开始探索作品"
                            state.isLoading -> "正在搜索…"
                            else -> "${state.results.size} 部已加载${state.nextCursor?.let { " · 还有更多" } ?: ""}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.hasUnappliedFilters) {
                    Text("筛选待应用", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            when {
                !state.supportsSelectedType -> EmptyState(
                    title = "当前数据源不支持此内容类型",
                    subtitle = "请选择当前数据源已经接入的内容分支。",
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                state.isLoading && state.results.isEmpty() -> LoadingState(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                !state.hasSearched -> EmptyState(
                    title = "从这里开始搜索",
                    subtitle = "支持按作品名称、作者或关键词查找。不同数据源提供的筛选条件可能不同。",
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                state.results.isEmpty() && state.errorMessage != null -> Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    ErrorBanner(state.errorMessage, onSearch)
                }
                state.results.isEmpty() -> EmptyState(
                    title = "没有找到匹配的作品",
                    subtitle = "尝试更换关键词、内容类型或筛选条件。",
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 94.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.errorMessage != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ErrorBanner(state.errorMessage, onSearch)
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
                            ) { LoadingState(Modifier.fillMaxSize()) }
                        }
                    } else if (state.nextCursor != null && !state.hasUnappliedFilters) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Button(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                                Text("加载更多")
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}
