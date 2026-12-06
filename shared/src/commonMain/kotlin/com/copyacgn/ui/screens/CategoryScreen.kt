package com.copyacgn.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.components.displayName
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
    // so tab restoration retains filters/results instead of resetting them.
    LaunchedEffect(controller, providerId) { controller.beginSession() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("作品分类", style = MaterialTheme.typography.headlineSmall)
            Text(
                "分类选项由当前 Provider 动态声明；不支持的筛选不会被发送。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.selectedType == null,
                onClick = { controller.selectType(null) },
                label = { Text("全部") },
            )
            ContentType.entries.forEach { type ->
                FilterChip(
                    selected = state.selectedType == type,
                    onClick = { controller.selectType(type) },
                    enabled = type in state.supportedTypes,
                    label = { Text(type.displayName()) },
                )
            }
        }
        if (state.selectedType == null && state.supportedTypes.size > 1) {
            Text(
                "先选择漫画、轻小说或动漫；各内容类型的题材与排序规则不同。",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.filterOptions?.groups?.forEach { group ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(group.label, style = MaterialTheme.typography.labelLarge)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    group.options.forEach { option ->
                        FilterChip(
                            selected = option.value in state.selectedFilters[group.dimension].orEmpty(),
                            onClick = { controller.toggleFilter(group.dimension, option.value) },
                            label = { Text(option.label + (option.count?.let { " ($it)" } ?: "")) },
                        )
                    }
                }
            }
        }
        if (state.filterOptions?.groups?.isNotEmpty() == true) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                Button(onClick = controller::applyFilters) { Text("应用筛选") }
            }
        }
        Spacer(Modifier.height(4.dp))
        when {
            state.isLoading && state.results.isEmpty() -> LoadingState(Modifier.fillMaxWidth().weight(1f))
            state.errorMessage != null && state.results.isEmpty() -> ErrorBanner(
                message = state.errorMessage,
                onRetry = controller::retry,
            )
            state.results.isEmpty() -> Column(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(
                    title = "当前目录没有可显示的作品",
                    subtitle = "切换内容类型，或尝试加载下一页。",
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                if (state.nextCursor != null && !state.hasUnappliedFilters) {
                    Button(onClick = controller::loadMore, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("继续加载")
                    }
                }
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.errorMessage != null) {
                    item { ErrorBanner(state.errorMessage, controller::retry) }
                }
                items(state.results, key = { it.id.value }) { work ->
                    WorkCard(work = work, onClick = { onOpenWork(work) }, modifier = Modifier.fillMaxWidth())
                }
                if (state.isLoadingMore) {
                    item { LoadingState(Modifier.fillMaxWidth().height(64.dp)) }
                } else if (state.nextCursor != null && !state.hasUnappliedFilters) {
                    item {
                        Button(onClick = controller::loadMore, modifier = Modifier.fillMaxWidth()) {
                            Text("加载更多")
                        }
                    }
                }
            }
        }
    }
}
