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
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.components.displayName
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("搜索作品") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    label = { Text("书名、作者或关键词") },
                    singleLine = true,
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
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = "开始搜索")
                }
            }

            // Use a simple horizontally scrolling Row here. The old search screen created
            // an additional LazyRow before creating its result LazyVerticalGrid on first entry.
            // Keeping the filter controls non-lazy reduces first-composition complexity.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.selectedType == null,
                    onClick = { onSelectType(null) },
                    label = { Text("全部") },
                )
                ContentType.entries.forEach { type ->
                    FilterChip(
                        selected = state.selectedType == type,
                        onClick = { onSelectType(type) },
                        enabled = type in state.supportedTypes,
                        label = { Text(type.displayName()) },
                        trailingIcon = if (type !in state.supportedTypes) {
                            { Text("未接入", style = MaterialTheme.typography.labelSmall) }
                        } else null,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            state.filterOptions?.groups?.forEach { group ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(group.label, style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        group.options.forEach { option ->
                            FilterChip(
                                selected = option.value in state.selectedFilters[group.dimension].orEmpty(),
                                onClick = { onToggleFilter(group.dimension, option.value) },
                                label = { Text(option.label + (option.count?.let { " ($it)" } ?: "")) },
                            )
                        }
                    }
                }
            }
            if (state.filterOptions?.groups?.isNotEmpty() == true) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                    Button(onClick = onApplyFilters) { Text("应用筛选") }
                }
            }

            when {
                !state.supportsSelectedType -> EmptyState(
                    title = "当前数据源不支持此内容类型",
                    subtitle = "请选择当前数据源已经接入的内容分支。",
                    modifier = Modifier.weight(1f),
                )
                state.isLoading && state.results.isEmpty() -> LoadingState(
                    modifier = Modifier.weight(1f),
                )
                !state.hasSearched -> EmptyState(
                    title = "搜索${state.selectedType?.displayName() ?: "全部作品"}",
                    subtitle = "输入书名、作者或关键词，然后点击搜索。",
                    modifier = Modifier.weight(1f),
                )
                else -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.errorMessage != null) {
                        item {
                            ErrorBanner(
                                message = state.errorMessage,
                                onRetry = onSearch,
                            )
                        }
                    }
                    if (state.results.isEmpty() && !state.isLoading) {
                        item {
                            EmptyState(
                                title = "没有找到作品",
                                subtitle = "更换关键词或内容类型后再试。",
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                            )
                        }
                    }
                    items(state.results, key = { it.id.value }) { work ->
                        WorkCard(
                            work = work,
                            onClick = { onOpenWork(work) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (state.isLoadingMore) {
                        item { LoadingState(Modifier.fillMaxWidth().height(72.dp)) }
                    } else if (state.nextCursor != null && !state.hasUnappliedFilters) {
                        item {
                            Button(
                                onClick = onLoadMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("加载更多")
                            }
                        }
                    }
                }
            }
        }
    }
}
