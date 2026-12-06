package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.ui.components.*
import com.copyacgn.ui.state.AppTab
import com.copyacgn.ui.state.AppUiState

@Composable
fun CollectionContent(state: AppUiState, onOpenWork: (WorkSummary) -> Unit, onSelectType: (ContentType?) -> Unit, modifier: Modifier = Modifier) {
    val works = when (state.selectedTab) { AppTab.RANK -> state.visibleCatalog.sortedBy { it.title }; else -> state.visibleCatalog }
    if (works.isEmpty() && !state.isCatalogLoading) {
        EmptyState("当前分类没有作品", "切换内容类型，或稍后重试。", modifier); return
    }
    LazyVerticalGrid(GridCells.Adaptive(156.dp), modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { CollectionHeader(state, onSelectType) }
        items(works, key = { it.id.value }) { work -> WorkCard(work, onClick = { onOpenWork(work) }) }
    }
}
@Composable
private fun CollectionHeader(state: AppUiState, onSelectType: (ContentType?) -> Unit) {
    Column {
        when (state.selectedTab) {
            AppTab.HOME -> {
                Text("发现好作品", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${state.providerDisplayName} · 漫画与轻小说", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AppTab.CATEGORY -> Text("按内容类型浏览", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            AppTab.RANK -> {
                Text("作品排行", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("当前目录按标题排序 · 并非实时云端榜单", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> Unit
        }
        Spacer(Modifier.height(16.dp)); ContentTypeFilter(state.selectedType, onSelectType); Spacer(Modifier.height(8.dp))
        state.selectedType?.let { type -> Card(Modifier.fillMaxWidth()) { Text("正在浏览：${type.displayName()}", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) } }
    }
}
