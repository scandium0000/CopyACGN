package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.WorkCover
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onToggleLibrary: () -> Unit,
    onTogglePinned: () -> Unit,
    onRetry: () -> Unit,
) {
    val detail = state.detail
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(detail?.summary?.title ?: "作品详情", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.isDetailLoading -> LoadingState(Modifier.padding(padding))
            detail == null -> Column(modifier = Modifier.padding(padding)) {
                state.errorMessage?.let { ErrorBanner(message = it, onRetry = onRetry) }
                Text(
                    text = state.errorMessage ?: "作品信息不可用。",
                    modifier = Modifier.padding(24.dp),
                )
            }
            else -> DetailContent(
                detail = detail,
                state = state,
                onToggleLibrary = onToggleLibrary,
                onTogglePinned = onTogglePinned,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun DetailContent(
    detail: WorkDetail,
    state: AppUiState,
    onToggleLibrary: () -> Unit,
    onTogglePinned: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val work = detail.summary
    val inLibrary = work.id in state.libraryIds
    val pinned = state.library.firstOrNull { it.contentId == work.id }?.pinned == true
    var reverseOrder by rememberSaveable(work.id.value) { mutableStateOf(false) }
    val orderedChapters = detail.structure.chapters.let { if (reverseOrder) it.asReversed() else it }
    val orderedEpisodes = (detail.structure as? ContentStructure.Anime)?.episodes
        ?.let { if (reverseOrder) it.asReversed() else it }
        .orEmpty()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth()) {
                WorkCover(work = work, modifier = Modifier.width(144.dp).aspectRatio(0.74f))
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = work.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(work.type.displayName(), color = MaterialTheme.colorScheme.primary)
                    Text(
                        text = work.authors.joinToString(" / "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = detail.status.displayName(),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val metadata = listOfNotNull(
                        work.releaseDate?.let { "日期：$it" },
                        work.platform?.let { "平台：$it" },
                        work.score?.let { "评分：$it" },
                        work.rank?.let { "排名：#$it" },
                    )
                    if (metadata.isNotEmpty()) {
                        Text(
                            metadata.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onToggleLibrary, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = if (inLibrary) Icons.Rounded.Check else Icons.Rounded.Add,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (inLibrary) "移出书架" else "加入书架")
                }
                if (inLibrary) {
                    FilledTonalButton(onClick = onTogglePinned, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Star, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (pinned) "取消置顶" else "置顶作品")
                    }
                }
            }
        }
        if (detail.tags.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(detail.tags) { tag ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(tag, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
        if (detail.credits.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("制作与相关人员", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    detail.credits.forEach { credit ->
                        val subtitle = listOfNotNull(
                            credit.relation.takeIf { it.isNotBlank() },
                            credit.careers.takeIf { it.isNotEmpty() }?.joinToString(" / "),
                            credit.personType,
                        ).joinToString(" · ")
                        Text(credit.name + if (subtitle.isBlank()) "" else " · $subtitle")
                    }
                }
            }
        }
        item {
            Column {
                Text("简介", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(detail.description, style = MaterialTheme.typography.bodyLarge)
            }
        }
        state.progress[work.id]?.let { progress ->
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("最近进度", fontWeight = FontWeight.SemiBold)
                        Text(progress.payload.displayText())
                    }
                }
            }
        }
        item {
            val count = if (detail.structure is ContentStructure.Anime) orderedEpisodes.size else orderedChapters.size
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${if (detail.structure is ContentStructure.Anime) "剧集" else "目录"}（$count）",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (count > 1) {
                    FilterChip(
                        selected = reverseOrder,
                        onClick = { reverseOrder = !reverseOrder },
                        label = { Text(if (reverseOrder) "倒序" else "正序") },
                    )
                }
            }
        }
        if (detail.structure is ContentStructure.Anime) {
            items(orderedEpisodes, key = { it.id.value }) { episode ->
                StructureRow(
                    title = "${episode.number?.let { "第 $it 集 · " } ?: ""}${episode.title}",
                    subtitle = episode.durationMs?.let { "时长 ${it / 60_000} 分钟" } ?: "单集",
                )
            }
        } else {
            items(orderedChapters, key = { it.id.value }) { chapter ->
                StructureRow(
                    title = "${chapter.number?.let { "第 $it 话 · " } ?: ""}${chapter.title}",
                    subtitle = chapter.volumeId?.value ?: work.type.displayName(),
                )
            }
        }
        item {
            Text(
                text = if (detail.structure is ContentStructure.Anime) {
                    "当前展示动漫目录与剧集结构。播放源需要独立 Provider、内容权利审查和播放能力验证。"
                } else {
                    "当前展示 Provider 目录。正文和漫画页面将在 C2 阅读器阶段接入。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StructureRow(title: String, subtitle: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun WorkStatus.displayName(): String = when (this) {
    WorkStatus.ONGOING -> "连载中"
    WorkStatus.COMPLETED -> "已完结"
    WorkStatus.HIATUS -> "休刊"
    WorkStatus.UNKNOWN -> "状态未知"
}

private fun ProgressPayload.displayText(): String = when (this) {
    is ProgressPayload.Novel -> "${chapterId.value} · $contentAnchor"
    is ProgressPayload.Manga -> "${chapterId.value} · 第 ${pageIndex + 1} 页"
    is ProgressPayload.Anime -> "${episodeId.value} · ${positionMs / 1000} 秒"
}
