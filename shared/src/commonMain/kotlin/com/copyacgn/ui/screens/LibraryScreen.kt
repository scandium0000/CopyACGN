package com.copyacgn.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.ui.components.ContentTypeFilter
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.WorkCover
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppUiState

@Composable
fun LibraryScreen(
    state: AppUiState,
    onOpenWork: (WorkSummary) -> Unit,
    onSetPinned: (ContentId, Boolean) -> Unit,
    onSelectType: (ContentType?) -> Unit,
) {
    val worksById = state.visibleCatalog.associateBy { it.id }
    val entries = state.library.mapNotNull { entry ->
        worksById[entry.contentId]?.let { work -> Triple(entry, work, state.progress[entry.contentId]) }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ContentTypeFilter(
                selectedType = state.selectedType,
                onSelect = onSelectType,
                supportedTypes = state.providerSupportedTypes,
            )
        }
        if (entries.isEmpty()) {
            item {
                EmptyState(
                    title = if (state.library.isEmpty()) "书架还是空的" else "当前内容分支没有收藏",
                    subtitle = "打开作品详情并选择“加入书架”，收藏会立即显示在这里。书架目前仅保存在本次运行中。",
                    modifier = Modifier.fillParentMaxSize(),
                )
            }
            return@LazyColumn
        }
        item {
            Text(
                text = "${entries.size} 部作品 · 内存书架",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(entries, key = { it.first.contentId.value }) { (entry, work, progress) ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clickable { onOpenWork(work) },
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WorkCover(work = work, modifier = Modifier.width(88.dp).aspectRatio(0.74f))
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = work.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = work.type.displayName(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = progress?.payload?.shortText() ?: "暂无阅读或观看进度",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FilledTonalButton(
                            onClick = { onSetPinned(work.id, !entry.pinned) },
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (entry.pinned) "取消置顶" else "置顶")
                        }
                    }
                }
            }
        }
    }
}

private fun ProgressPayload.shortText(): String = when (this) {
    is ProgressPayload.Novel -> "读到 ${chapterId.value}"
    is ProgressPayload.Manga -> "读到第 ${pageIndex + 1} 页"
    is ProgressPayload.Anime -> "看到 ${positionMs / 1000} 秒"
}
