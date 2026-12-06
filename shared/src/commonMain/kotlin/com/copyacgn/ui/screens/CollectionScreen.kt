package com.copyacgn.ui.screens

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.ui.components.ContentTypeFilter
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppTab
import com.copyacgn.ui.state.AppUiState

@Composable
fun CollectionContent(
    state: AppUiState,
    onOpenWork: (WorkSummary) -> Unit,
    onSelectType: (com.copyacgn.domain.model.ContentType?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val works = when (state.selectedTab) {
        AppTab.RANK -> state.visibleCatalog.sortedBy { it.title }
        else -> state.visibleCatalog
    }
    if (works.isEmpty() && !state.isCatalogLoading) {
        EmptyState(
            title = "当前分类没有作品",
            subtitle = "切换内容类型，或稍后重试。",
            modifier = modifier,
        )
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            CollectionHeader(state = state, onSelectType = onSelectType)
        }
        items(works, key = { it.id.value }) { work ->
            WorkCard(work = work, onClick = { onOpenWork(work) })
        }
    }
}

@Composable
private fun CollectionHeader(
    state: AppUiState,
    onSelectType: (com.copyacgn.domain.model.ContentType?) -> Unit,
) {
    Column {
        when (state.selectedTab) {
            AppTab.HOME -> {
                Text(
                    text = "发现好作品",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "离线 Provider · 漫画、轻小说与动漫",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppTab.CATEGORY -> {
                Text(
                    text = "按内容类型浏览",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            AppTab.RANK -> {
                Text(
                    text = "作品排行",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "离线演示数据 · 按标题排序",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> Unit
        }
        Spacer(Modifier.height(16.dp))
        ContentTypeFilter(
            selectedType = state.selectedType,
            onSelect = onSelectType,
        )
        Spacer(Modifier.height(8.dp))
        state.selectedType?.let { type ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "正在浏览：${type.displayName()}",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
