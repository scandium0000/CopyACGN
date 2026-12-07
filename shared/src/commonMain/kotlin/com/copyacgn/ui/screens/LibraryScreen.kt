package com.copyacgn.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val entries = state.library
        .sortedWith(compareByDescending<com.copyacgn.domain.model.LibraryEntry> { it.pinned }.thenByDescending { it.addedAtEpochMs })
        .mapNotNull { entry ->
            worksById[entry.contentId]?.let { work -> Triple(entry, work, state.progress[entry.contentId]) }
        }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 94.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.padding(horizontal = 4.dp)) {
                    Text("我的书架", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "收藏的漫画、轻小说与动漫集中在这里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ContentTypeFilter(
                    selectedType = state.selectedType,
                    onSelect = onSelectType,
                    supportedTypes = state.providerSupportedTypes,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("收藏内容", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("${entries.size} 部", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (entries.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    title = if (state.library.isEmpty()) "书架还是空的" else "当前内容分支没有收藏",
                    subtitle = "打开作品详情并选择“加入书架”，收藏就会显示在这里。书架目前仅保存在本次运行中。",
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                )
            }
        } else {
            items(entries, key = { it.first.contentId.value }) { (entry, work, progress) ->
                LibraryWorkCard(
                    work = work,
                    isPinned = entry.pinned,
                    progressText = progress?.payload?.shortText() ?: "暂无阅读或观看进度",
                    onOpen = { onOpenWork(work) },
                    onTogglePinned = { onSetPinned(work.id, !entry.pinned) },
                )
            }
        }
    }
}

@Composable
private fun LibraryWorkCard(
    work: WorkSummary,
    isPinned: Boolean,
    progressText: String,
    onOpen: () -> Unit,
    onTogglePinned: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column {
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(0.73f),
            ) {
                WorkCover(
                    work = work,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    showFallbackText = false,
                )
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                ) {
                    IconButton(onClick = onTogglePinned) {
                        Icon(
                            Icons.Rounded.Star,
                            contentDescription = if (isPinned) "取消置顶" else "置顶作品",
                            tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    work.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    work.type.displayName(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    progressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun ProgressPayload.shortText(): String = when (this) {
    is ProgressPayload.Novel -> "读到 ${chapterId.value}"
    is ProgressPayload.Manga -> "读到第 ${pageIndex + 1} 页"
    is ProgressPayload.Anime -> "看到 ${positionMs / 1000} 秒"
}
