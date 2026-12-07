package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.HomeController
import com.copyacgn.ui.state.HomeShelfUiState
import com.copyacgn.ui.state.HomeUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeMoreScreen(
    type: ContentType,
    state: HomeUiState,
    controller: HomeController,
    onBack: () -> Unit,
    onOpenWork: (WorkSummary) -> Unit,
) {
    val shelf = state.shelves[type] ?: HomeShelfUiState()
    val gridState = rememberLazyGridState()
    val shouldLoadMore by remember(
        gridState,
        shelf.items.size,
        shelf.nextCursor,
        shelf.isLoading,
        shelf.isLoadingMore,
        shelf.errorMessage,
    ) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - PREFETCH_THRESHOLD
        }
    }

    LaunchedEffect(
        shouldLoadMore,
        shelf.nextCursor,
        shelf.isLoading,
        shelf.isLoadingMore,
        shelf.errorMessage,
        type,
    ) {
        // Stop automatic retries after a failed page. The visible retry action is explicit.
        if (
            shouldLoadMore &&
            shelf.nextCursor != null &&
            !shelf.isLoading &&
            !shelf.isLoadingMore &&
            shelf.errorMessage == null
        ) {
            controller.loadMore(type)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("更多${type.displayName()}") },
                actions = {
                    IconButton(
                        onClick = { controller.refresh(type) },
                        enabled = !shelf.isLoading && !shelf.isLoadingMore,
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新目录")
                    }
                },
            )
        },
    ) { padding ->
        when {
            shelf.isLoading && shelf.items.isEmpty() -> LoadingState(Modifier.padding(padding))
            shelf.errorMessage != null && shelf.items.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("加载${type.displayName()}失败", style = MaterialTheme.typography.titleMedium)
                    Text(shelf.errorMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { controller.retry(type) }) { Text("重试") }
                }
            }
            shelf.items.isEmpty() -> EmptyState(
                title = "暂无更多作品",
                subtitle = "当前数据源没有返回可展示的作品。",
                modifier = Modifier.padding(padding),
            )
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "已加载 ${shelf.items.size} 部作品${if (shelf.hasMore) " · 向下滚动继续加载" else " · 当前数据源未提供下一页"}",
                            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(shelf.items, key = { it.id.value }) { work ->
                        WorkCard(work = work, onClick = { onOpenWork(work) })
                    }
                    if (shelf.isLoadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (shelf.errorMessage != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(shelf.errorMessage, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { controller.retry(type) }) { Text("重试加载") }
                            }
                        }
                    } else if (!shelf.hasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "当前数据源未提供更多页",
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val PREFETCH_THRESHOLD = 6
