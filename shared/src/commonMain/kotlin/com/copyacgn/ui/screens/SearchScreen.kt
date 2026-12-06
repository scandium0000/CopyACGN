package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.ui.components.ContentTypeFilter
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.state.AppUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectType: (ContentType?) -> Unit,
    onOpenWork: (WorkSummary) -> Unit,
) {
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
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                label = { Text("书名、作者、标签或简介") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空搜索")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
            Spacer(Modifier.height(12.dp))
            ContentTypeFilter(selectedType = state.selectedType, onSelect = onSelectType)
            Spacer(Modifier.height(8.dp))
            state.errorMessage?.let { ErrorBanner(message = it, onRetry = onSearch) }
            when {
                state.isSearching -> LoadingState()
                !state.hasSearched -> EmptyState(
                    title = "搜索离线目录",
                    subtitle = "试试 Star、Mystery 或 CopyACGN Fixtures。",
                )
                state.searchResults.isEmpty() -> EmptyState(
                    title = "没有找到作品",
                    subtitle = "更换关键词或内容类型后再试。",
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(156.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(state.searchResults, key = { it.id.value }) { work ->
                        WorkCard(work = work, onClick = { onOpenWork(work) })
                    }
                }
            }
        }
    }
}
