package com.copyacgn.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.Chapter
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.components.WorkCover
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.reader.displaySourceText
import com.copyacgn.ui.state.AppUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onToggleLibrary: () -> Unit,
    onRetry: () -> Unit,
    onOpenReading: (ContentType, String) -> Unit,
    onOpenEpisode: (ContentId, Episode, EpisodeLine) -> Unit,
) {
    val detail = state.detail
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(displaySourceText(detail?.summary?.title ?: "作品详情"), maxLines = 1) },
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
            detail == null -> Column(modifier = Modifier.fillMaxSize().padding(padding)) {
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
                onOpenReading = onOpenReading,
                onOpenEpisode = onOpenEpisode,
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
    onOpenReading: (ContentType, String) -> Unit,
    onOpenEpisode: (ContentId, Episode, EpisodeLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val work = detail.summary
    val inLibrary = work.id in state.libraryIds
    val readingTarget = resolveDetailReadingTarget(detail, state.progress[work.id])
    val animeStructure = detail.structure as? ContentStructure.Anime
    val animePlaybackTarget = animeStructure?.let(::defaultAnimePlaybackTarget)
    var reverseOrder by rememberSaveable(work.id.value) { mutableStateOf(false) }
    var descriptionExpanded by rememberSaveable(work.id.value) { mutableStateOf(false) }
    val orderedChapters = detail.structure.chapters.let { if (reverseOrder) it.asReversed() else it }
    val orderedLines = animeStructure?.lines
        ?.let { if (reverseOrder) it.asReversed() else it }
        .orEmpty()
    val orderedEpisodes = animeStructure?.episodes
        ?.let { if (reverseOrder) it.asReversed() else it }
        .orEmpty()
    val knownLineIds = orderedLines.mapTo(mutableSetOf()) { it.id }
    val fallbackLines = orderedEpisodes.map { it.lineId }.distinct()
        .filterNot { it in knownLineIds }
        .mapIndexed { index, lineId ->
            EpisodeLine(lineId, "线路 ${orderedLines.size + index + 1}")
        }
    val displayLines = orderedLines + fallbackLines
    val episodesByLine = orderedEpisodes.groupBy { it.lineId }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Account for 14 dp side insets and 8 dp gaps; keep cells close to 88 dp wide.
        val gridColumns = ((maxWidth - 28.dp + 8.dp) / 96.dp).toInt().coerceIn(1, 6)
        LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    WorkCover(
                        work = work,
                        modifier = Modifier.width(128.dp).aspectRatio(0.73f),
                        cornerRadius = 13.dp,
                        showFallbackText = false,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            displaySourceText(work.title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Text(
                                work.type.displayName(),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (work.authors.isNotEmpty()) {
                            Text(
                                displaySourceText(work.authors.joinToString(" / ")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            detail.status.displayName(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val metadata = listOfNotNull(
                            work.releaseDate?.let { "日期 $it" },
                            work.platform?.let { "平台 $it" },
                            work.score?.let { "评分 $it" },
                            work.rank?.let { "排名 #$it" },
                        )
                        if (metadata.isNotEmpty()) {
                            Text(
                                displaySourceText(metadata.joinToString("\n")),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onToggleLibrary, modifier = Modifier.weight(0.9f)) {
                    Icon(if (inLibrary) Icons.Rounded.Check else Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(7.dp))
                    Text(detailCollectionLabel(work.type, inLibrary), maxLines = 1)
                }
                Button(
                    onClick = {
                        if (animeStructure != null) {
                            animePlaybackTarget?.let { target ->
                                onOpenEpisode(work.id, target.episode, target.line)
                            }
                        } else {
                            readingTarget?.let { onOpenReading(it.type, it.sectionId) }
                        }
                    },
                    modifier = Modifier.weight(1.1f),
                    enabled = if (animeStructure != null) animePlaybackTarget != null else readingTarget != null,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        displaySourceText(
                            when {
                                animeStructure != null && animePlaybackTarget != null -> "播放视频"
                                animeStructure != null -> "暂无可播放剧集"
                                else -> readingTarget?.label ?: "暂无可读内容"
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (detail.tags.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    DetailSectionTitle("作品标签", "${detail.tags.size} 个")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(detail.tags.distinct()) { tag ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Text(displaySourceText(tag), modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        if (detail.credits.isNotEmpty()) {
            item {
                DetailSectionCard(title = "制作与相关人员") {
                    detail.credits.forEach { credit ->
                        val subtitle = listOfNotNull(
                            credit.relation.takeIf { it.isNotBlank() },
                            credit.careers.takeIf { it.isNotEmpty() }?.joinToString(" / "),
                            credit.personType,
                        ).joinToString(" · ")
                        Text(
                            displaySourceText(credit.name + if (subtitle.isBlank()) "" else " · $subtitle"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        item {
            DetailSectionCard(title = "作品简介") {
                val description = displaySourceText(detail.description.ifBlank { "数据源暂未提供作品简介。" })
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (descriptionExpanded) Int.MAX_VALUE else 5,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail.description.length > 180) {
                    OutlinedButton(onClick = { descriptionExpanded = !descriptionExpanded }) {
                        Text(if (descriptionExpanded) "收起简介" else "展开全部")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (detail.structure is ContentStructure.Anime) "剧集目录" else "作品目录",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    val count = if (detail.structure is ContentStructure.Anime) orderedEpisodes.size else orderedChapters.size
                    Text("共 $count 项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if ((if (detail.structure is ContentStructure.Anime) orderedEpisodes.size else orderedChapters.size) > 1) {
                    FilterChip(
                        selected = reverseOrder,
                        onClick = { reverseOrder = !reverseOrder },
                        label = { Text(if (reverseOrder) "倒序排列" else "正序排列") },
                    )
                }
            }
        }

        if (animeStructure != null) {
            displayLines.forEach { line ->
                val lineEpisodes = episodesByLine[line.id].orEmpty()
                item(key = "episode-line:${line.id.value}") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(displaySourceText(line.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("${lineEpisodes.size} 集", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(
                    count = (lineEpisodes.size + gridColumns - 1) / gridColumns,
                    key = { rowIndex -> "episode-row:${line.id.value}:$rowIndex" },
                ) { rowIndex ->
                    EpisodeGridRow(lineEpisodes, rowIndex, gridColumns) { episode ->
                        onOpenEpisode(work.id, episode, line)
                    }
                }
            }
        } else {
            items(
                count = (orderedChapters.size + gridColumns - 1) / gridColumns,
                key = { rowIndex -> "chapter-row:$rowIndex" },
            ) { rowIndex ->
                    ChapterGridRow(orderedChapters, rowIndex, gridColumns) { chapter ->
                        when (detail.structure) {
                            is ContentStructure.Manga -> onOpenReading(ContentType.MANGA, chapter.id.value)
                            is ContentStructure.LightNovel -> chapter.volumeId?.let {
                                onOpenReading(ContentType.LIGHT_NOVEL, it.value)
                            }
                            is ContentStructure.Anime -> Unit
                        }
                    }
            }
        }

        item {
            Text(
                text = if (detail.structure is ContentStructure.Anime) {
                    "选择剧集后会自动解析并启动播放器；当前线路不可用时按顺序尝试同集的其他线路。"
                } else {
                    "漫画和轻小说章节已接入阅读器；阅读位置会自动保存并支持继续阅读。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        }
    }
}

@Composable
private fun DetailSectionTitle(title: String, subtitle: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (subtitle != null) {
            Spacer(Modifier.width(8.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DetailSectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DetailSectionTitle(title)
            content()
        }
    }
}

@Composable
private fun EpisodeGridRow(
    episodes: List<Episode>,
    rowIndex: Int,
    columns: Int,
    onOpenEpisode: (Episode) -> Unit,
) {
    CompactGridRow(columns) { column ->
        val episode = episodes.getOrNull(rowIndex * columns + column)
        if (episode == null) {
            Spacer(Modifier.weight(1f))
        } else {
            CompactStructureCell(
                modifier = Modifier.weight(1f),
                title = episode.title.ifBlank { "第 ${episode.number ?: rowIndex * columns + column + 1} 集" },
                subtitle = episode.durationMs?.let { "${it / 60_000} 分钟" },
                onClick = { onOpenEpisode(episode) },
            )
        }
    }
}

@Composable
private fun ChapterGridRow(
    chapters: List<Chapter>,
    rowIndex: Int,
    columns: Int,
    onOpenSection: (Chapter) -> Unit,
) {
    CompactGridRow(columns) { column ->
        val chapter = chapters.getOrNull(rowIndex * columns + column)
        if (chapter == null) {
            Spacer(Modifier.weight(1f))
        } else {
            CompactStructureCell(
                modifier = Modifier.weight(1f),
                title = chapter.title.ifBlank { "第 ${chapter.number ?: rowIndex * columns + column + 1} 话" },
                subtitle = chapter.number?.let { "第 $it 话" },
                onClick = { onOpenSection(chapter) },
            )
        }
    }
}

@Composable
private fun CompactGridRow(columns: Int, content: @Composable RowScope.(Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(columns) { index -> content(index) }
    }
}

@Composable
private fun CompactStructureCell(
    modifier: Modifier,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 9.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                displaySourceText(title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun WorkStatus.displayName(): String = when (this) {
    WorkStatus.ONGOING -> "连载中"
    WorkStatus.COMPLETED -> "已完结"
    WorkStatus.HIATUS -> "休刊"
    WorkStatus.UNKNOWN -> "状态未知"
}

private data class DetailReadingTarget(
    val type: ContentType,
    val sectionId: String,
    val label: String,
)

/** Resolve a human-readable resume/start action without exposing provider IDs or text anchors. */
private fun resolveDetailReadingTarget(
    detail: WorkDetail,
    progress: ReadingProgress?,
): DetailReadingTarget? = when (val structure = detail.structure) {
    is ContentStructure.Manga -> {
        val saved = progress?.payload as? ProgressPayload.Manga
        val sectionId = saved?.chapterId?.value ?: structure.chapters.firstOrNull()?.id?.value
        if (sectionId == null) {
            null
        } else {
            val chapter = if (saved != null) {
                structure.chapters.firstOrNull { it.id.value == sectionId }
            } else {
                structure.chapters.firstOrNull()
            }
            val action = if (saved != null) "继续阅读" else "开始阅读"
            val title = chapter?.title?.takeIf { it.isNotBlank() }
                ?: if (saved != null) "上次进度" else "第一话"
            DetailReadingTarget(ContentType.MANGA, sectionId, "$action · $title")
        }
    }
    is ContentStructure.LightNovel -> {
        val saved = progress?.payload as? ProgressPayload.Novel
        val savedVolumeId = saved?.volumeId?.value
            ?: saved?.chapterId?.value?.removePrefix("volume-")
        val targetVolume = if (savedVolumeId != null) {
            structure.volumes.firstOrNull { it.id.value == savedVolumeId }
        } else {
            structure.volumes.firstOrNull()
        }
        val firstChapterVolumeId = structure.chapters.firstOrNull { it.volumeId != null }?.volumeId?.value
        val sectionId = savedVolumeId ?: targetVolume?.id?.value ?: firstChapterVolumeId
        if (sectionId == null) {
            null
        } else {
            val action = if (saved != null) "继续阅读" else "开始阅读"
            val title = targetVolume?.title?.takeIf { it.isNotBlank() }
                ?: if (saved != null) "上次进度" else "第一卷"
            DetailReadingTarget(ContentType.LIGHT_NOVEL, sectionId, "$action · $title")
        }
    }
    is ContentStructure.Anime -> null
}
