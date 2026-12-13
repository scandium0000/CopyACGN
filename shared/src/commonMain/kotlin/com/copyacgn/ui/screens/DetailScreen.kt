package com.copyacgn.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.Chapter
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentOrigin
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.DetailDownloadSelection
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.DownloadSelectionItem
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.DownloadTask
import com.copyacgn.domain.model.DownloadStatus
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
    onRequestDownload: (DetailDownloadSelection) -> Unit = {},
    onOpenDownloadedFile: (String) -> Boolean = { false },
) {
    val detail = state.detail
    val selectableItems = detail?.let(::detailDownloadItems).orEmpty()
    val availableDownloadItems = detail?.let { current ->
        detailDownloadItems(current).filter { item ->
            !findSectionDownloadTask(state.downloadTasks, current.summary.id.value, item.id, item.groupId, item.title)
                .isUnavailableForRedownload()
        }
    }.orEmpty()
    var selectionMode by rememberSaveable(detail?.summary?.id?.value) { mutableStateOf(false) }
    var selectedKeys by remember(detail?.summary?.id?.value) { mutableStateOf(emptySet<String>()) }
    var pendingDownloadSelection by remember(detail?.summary?.id?.value) { mutableStateOf<DetailDownloadSelection?>(null) }
    val allSelected = availableDownloadItems.isNotEmpty() && selectedKeys.containsAll(availableDownloadItems.map { it.key })
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectionMode) {
                            "已选 ${selectedKeys.size} ${detail?.summary?.type?.downloadCounterUnit().orEmpty()}"
                        } else {
                            displaySourceText(detail?.summary?.title ?: "作品详情")
                        },
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (detail != null && selectionMode) {
                        TextButton(onClick = {
                            selectedKeys = if (allSelected) emptySet() else availableDownloadItems.map { it.key }.toSet()
                        }) {
                            Text(if (allSelected) "取消全选" else "全选")
                        }
                        IconButton(onClick = { selectionMode = false; selectedKeys = emptySet() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "退出下载选择")
                        }
                    } else if (detail != null) {
                        IconButton(onClick = { selectionMode = true; selectedKeys = emptySet() }, enabled = selectableItems.isNotEmpty()) {
                            DownloadGlyph(Modifier.size(30.dp).semantics { contentDescription = "选择下载内容" })
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (detail != null && selectionMode) {
                Surface(tonalElevation = 4.dp) {
                    Button(
                        onClick = {
                            val work = detail.summary
                            val chosen = availableDownloadItems.filter { it.key in selectedKeys }
                            if (chosen.isNotEmpty()) {
                                pendingDownloadSelection = DetailDownloadSelection(
                                    contentId = work.id.value,
                                    workTitle = work.title,
                                    author = work.authors.joinToString(" / "),
                                    contentType = work.type.toDownloadContentType(),
                                    items = chosen,
                                )
                            }
                        },
                        enabled = selectedKeys.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 48.dp),
                    ) {
                        DownloadGlyph(tint = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("下载所选 ${selectedKeys.size} 个${detail.summary.type.downloadUnit()}")
                    }
                }
            }
        },
    ) { padding ->
        when {
            state.isDetailLoading && detail == null -> LoadingState(Modifier.padding(padding))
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
                onOpenDownloadedFile = onOpenDownloadedFile,
                selectionMode = selectionMode,
                selectedKeys = selectedKeys,
                onToggleSelection = { item ->
                    selectedKeys = toggleDownloadSelection(selectedKeys, item)
                },
                modifier = Modifier.padding(padding),
            )
        }
    }
    pendingDownloadSelection?.let { selection ->
        AlertDialog(
            onDismissRequest = { pendingDownloadSelection = null },
            title = { Text("确认加入下载") },
            text = { Text("将为「${selection.workTitle}」创建 ${selection.items.size} 个下载任务。输出格式：${selection.contentType.downloadFormatLabel()}。下载任务会显示在下载管理中。") },
            confirmButton = { TextButton(onClick = { pendingDownloadSelection = null; selectionMode = false; selectedKeys = emptySet(); onRequestDownload(selection) }) { Text("确认下载") } },
            dismissButton = { TextButton(onClick = { pendingDownloadSelection = null }) { Text("再检查一下") } },
        )
    }
}

@Composable
private fun DownloadGlyph(
    modifier: Modifier = Modifier.size(30.dp),
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Canvas(modifier) {
        val stroke = size.minDimension * 0.085f
        val centerX = size.width * 0.5f
        drawLine(tint, Offset(centerX, size.height * 0.10f), Offset(centerX, size.height * 0.61f), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.28f, size.height * 0.43f), Offset(centerX, size.height * 0.66f), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.72f, size.height * 0.43f), Offset(centerX, size.height * 0.66f), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.18f, size.height * 0.65f), Offset(size.width * 0.18f, size.height * 0.88f), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.18f, size.height * 0.88f), Offset(size.width * 0.82f, size.height * 0.88f), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.82f, size.height * 0.88f), Offset(size.width * 0.82f, size.height * 0.65f), stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun DetailContent(
    detail: WorkDetail,
    state: AppUiState,
    onToggleLibrary: () -> Unit,
    onOpenReading: (ContentType, String) -> Unit,
    onOpenEpisode: (ContentId, Episode, EpisodeLine) -> Unit,
    onOpenDownloadedFile: (String) -> Boolean,
    selectionMode: Boolean,
    selectedKeys: Set<String>,
    onToggleSelection: (DownloadSelectionItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val work = detail.summary
    val inLibrary = work.id in state.libraryIds
    val readingTarget = resolveDetailReadingTarget(detail, state.progress[work.id])
    val animeStructure = detail.structure as? ContentStructure.Anime
    val animePlaybackTarget = animeStructure?.let { resolveAnimeResumeTarget(it, state.progress[work.id]) }
    val workProgress = state.progress[work.id]
    val animeProgress = workProgress?.payload as? ProgressPayload.Anime
    val preferredDownloadedTask = when {
        animePlaybackTarget != null -> state.downloadTasks.firstOrNull { task ->
            task.contentId == work.id.value && task.contentType == DownloadContentType.ANIME &&
                task.itemId == animePlaybackTarget.episode.id.value &&
                task.groupId.orEmpty() == animePlaybackTarget.line.id.value &&
                task.status == DownloadStatus.COMPLETED && !task.outputPath.isNullOrBlank()
        }
        readingTarget != null -> state.downloadTasks.firstOrNull { task ->
            task.contentId == work.id.value && task.itemId == readingTarget.sectionId &&
                task.status == DownloadStatus.COMPLETED && !task.outputPath.isNullOrBlank()
        }
        else -> null
    } ?: state.downloadTasks.firstOrNull { task ->
        work.origin == ContentOrigin.LOCAL && task.contentId == work.id.value &&
            task.status == DownloadStatus.COMPLETED && !task.outputPath.isNullOrBlank()
    }
    var reverseOrder by rememberSaveable(work.id.value) { mutableStateOf(false) }
    var descriptionExpanded by rememberSaveable(work.id.value) { mutableStateOf(false) }
    val downloadableChapters = when (val structure = detail.structure) {
        is ContentStructure.LightNovel -> if (structure.volumes.isNotEmpty()) {
            structure.volumes.map { volume ->
                Chapter(
                    id = ChapterId(volume.id.value),
                    title = volume.title,
                    volumeId = volume.id,
                    number = volume.number,
                )
            }
        } else {
            structure.chapters.filter { it.volumeId != null }.distinctBy { it.volumeId }
        }
        else -> detail.structure.chapters
    }
    val orderedChapters = downloadableChapters.let { if (reverseOrder) it.asReversed() else it }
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
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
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
                        val openedLocally = preferredDownloadedTask?.outputPath?.let(onOpenDownloadedFile) == true
                        if (!openedLocally) {
                            if (animeStructure != null) {
                                animePlaybackTarget?.let { target ->
                                    onOpenEpisode(work.id, target.episode, target.line)
                                }
                            } else {
                                readingTarget?.let { onOpenReading(it.type, it.sectionId) }
                            }
                        }
                    },
                    modifier = Modifier.weight(1.1f),
                    enabled = preferredDownloadedTask != null ||
                        if (animeStructure != null) animePlaybackTarget != null else readingTarget != null,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        displaySourceText(
                            when {
                                preferredDownloadedTask != null -> if (animeStructure != null) "打开已下载视频" else "打开离线内容"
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

        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = displaySourceText(detail.description.ifBlank { "数据源暂未提供作品简介。" }),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail.description.length > 180) {
                    TextButton(onClick = { descriptionExpanded = !descriptionExpanded }) {
                        Text(if (descriptionExpanded) "收起简介" else "展开全部")
                    }
                }
            }
        }

        if (detail.tags.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(detail.tags.distinct()) { tag ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Text(
                                displaySourceText(tag),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val count = if (detail.structure is ContentStructure.Anime) orderedEpisodes.size else orderedChapters.size
                val directoryTitle = when (detail.structure) {
                    is ContentStructure.Manga -> "章节目录"
                    is ContentStructure.LightNovel -> "分卷目录"
                    is ContentStructure.Anime -> "剧集目录"
                }
                Text(
                    "$directoryTitle（$count）",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (count > 1) {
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
                    EpisodeGridRow(
                        episodes = lineEpisodes,
                        rowIndex = rowIndex,
                        columns = gridColumns,
                        lineId = line.id.value,
                        selectedKeys = selectedKeys,
                        downloadTask = { episode -> findSectionDownloadTask(state.downloadTasks, work.id.value, episode.id.value, line.id.value, episode.title) },
                        lastReadEpisodeId = animeProgress?.episodeId?.value.takeIf { animeProgress?.seasonId == line.id },
                    ) { episode ->
                        val task = findSectionDownloadTask(state.downloadTasks, work.id.value, episode.id.value, line.id.value, episode.title)
                        if (selectionMode) {
                            if (!task.isUnavailableForRedownload()) onToggleSelection(DownloadSelectionItem(episode.id.value, episode.title, line.id.value))
                        } else {
                            val openedLocally = task?.outputPath?.let(onOpenDownloadedFile) == true
                            if (!openedLocally) onOpenEpisode(work.id, episode, line)
                        }
                    }
                }
            }
        } else {
            items(
                count = (orderedChapters.size + gridColumns - 1) / gridColumns,
                key = { rowIndex -> "chapter-row:$rowIndex" },
            ) { rowIndex ->
                    ChapterGridRow(
                        chapters = orderedChapters,
                        rowIndex = rowIndex,
                        columns = gridColumns,
                        selectedKeys = selectedKeys,
                        selectionKey = { chapter -> chapterDownloadItem(detail.structure, chapter)?.key.orEmpty() },
                        downloadTask = { chapter ->
                            chapterDownloadItem(detail.structure, chapter)?.let { item ->
                                findSectionDownloadTask(state.downloadTasks, work.id.value, item.id, item.groupId, item.title)
                            }
                        },
                        lastReadSectionId = when (val payload = workProgress?.payload) {
                            is ProgressPayload.Manga -> payload.chapterId.value
                            is ProgressPayload.Novel -> payload.volumeId?.value ?: payload.chapterId.value.removePrefix("volume-")
                            else -> null
                        },
                    ) { chapter ->
                        val item = chapterDownloadItem(detail.structure, chapter)
                        val task = item?.let { findSectionDownloadTask(state.downloadTasks, work.id.value, it.id, it.groupId, it.title) }
                        if (selectionMode) {
                            if (!task.isUnavailableForRedownload()) item?.let(onToggleSelection)
                        } else {
                            val openedLocally = task?.outputPath?.let(onOpenDownloadedFile) == true
                            if (!openedLocally) {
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
    lineId: String,
    selectedKeys: Set<String>,
    downloadTask: (Episode) -> DownloadTask?,
    lastReadEpisodeId: String?,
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
                selected = "$lineId::${episode.id.value}" in selectedKeys,
                downloaded = downloadTask(episode).isDownloadedFileReady(),
                lastRead = episode.id.value == lastReadEpisodeId,
                statusText = downloadTask(episode).downloadStatusLabel(),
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
    selectedKeys: Set<String>,
    selectionKey: (Chapter) -> String,
    downloadTask: (Chapter) -> DownloadTask?,
    lastReadSectionId: String?,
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
                subtitle = null,
                selected = selectionKey(chapter) in selectedKeys,
                downloaded = downloadTask(chapter).isDownloadedFileReady(),
                lastRead = chapterDownloadItemForReadId(chapter) == lastReadSectionId,
                statusText = downloadTask(chapter).downloadStatusLabel(),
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
    selected: Boolean = false,
    downloaded: Boolean = false,
    lastRead: Boolean = false,
    statusText: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            if (selected || lastRead || downloaded) 2.dp else 1.dp,
            when {
                lastRead || selected -> MaterialTheme.colorScheme.primary
                downloaded -> Color(0xFFFF9800)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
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
            val secondary = listOfNotNull(subtitle, statusText).joinToString(" · ").takeIf { it.isNotBlank() }
            if (secondary != null) {
                Text(
                    secondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (downloaded && !lastRead) Color(0xFFFF9800) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun toggleDownloadSelection(
    selectedKeys: Set<String>,
    item: DownloadSelectionItem,
): Set<String> = if (item.key in selectedKeys) selectedKeys - item.key else selectedKeys + item.key

internal fun detailDownloadItems(detail: WorkDetail): List<DownloadSelectionItem> = when (val structure = detail.structure) {
    is ContentStructure.Manga -> structure.chapters.map { DownloadSelectionItem(it.id.value, it.title) }
    is ContentStructure.LightNovel -> if (structure.volumes.isNotEmpty()) {
        structure.volumes.map { DownloadSelectionItem(it.id.value, it.title) }
    } else {
        structure.chapters.mapNotNull { chapter ->
            chapter.volumeId?.let { DownloadSelectionItem(it.value, chapter.title) }
        }.distinctBy { it.id }
    }
    is ContentStructure.Anime -> structure.episodes.map { episode ->
        DownloadSelectionItem(episode.id.value, episode.title, episode.lineId.value)
    }.distinctBy { it.key }
}

private fun chapterDownloadItem(structure: ContentStructure, chapter: Chapter): DownloadSelectionItem? = when (structure) {
    is ContentStructure.Manga -> DownloadSelectionItem(chapter.id.value, chapter.title)
    is ContentStructure.LightNovel -> chapter.volumeId?.let { DownloadSelectionItem(it.value, chapter.title) }
    is ContentStructure.Anime -> null
}

private fun ContentType.toDownloadContentType(): DownloadContentType = when (this) {
    ContentType.MANGA -> DownloadContentType.MANGA
    ContentType.LIGHT_NOVEL -> DownloadContentType.LIGHT_NOVEL
    ContentType.ANIME -> DownloadContentType.ANIME
}

private fun ContentType.downloadUnit(): String = when (this) {
    ContentType.MANGA -> "章节"
    ContentType.LIGHT_NOVEL -> "分卷"
    ContentType.ANIME -> "剧集"
}

internal fun ContentType.downloadCounterUnit(): String = when (this) {
    ContentType.MANGA -> "话"
    ContentType.LIGHT_NOVEL -> "卷"
    ContentType.ANIME -> "集"
}

private fun DownloadContentType.downloadFormatLabel(): String = when (this) {
    DownloadContentType.MANGA -> "CBZ"
    DownloadContentType.LIGHT_NOVEL -> "EPUB"
    DownloadContentType.ANIME -> "MP4（HLS 导出）"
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


private fun findSectionDownloadTask(
    tasks: List<DownloadTask>,
    contentId: String,
    itemId: String,
    groupId: String?,
    itemTitle: String,
): DownloadTask? {
    val matches = tasks.filter { task ->
        if (task.contentId != contentId) false
        else if (task.itemId != null) task.itemId == itemId && task.groupId.orEmpty() == groupId.orEmpty()
        else task.contentTitle.endsWith(" - $itemTitle")
    }
    return matches.maxWithOrNull(
        compareBy<DownloadTask> {
            it.status == DownloadStatus.COMPLETED && !it.outputPath.isNullOrBlank()
        }.thenBy {
            it.status in setOf(
                DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING,
                DownloadStatus.PAUSED, DownloadStatus.PACKAGING, DownloadStatus.VERIFYING,
            )
        }.thenBy { it.updatedAtEpochMs },
    )
}

private fun DownloadTask?.isDownloadedFileReady(): Boolean = this?.let {
    it.status == DownloadStatus.COMPLETED && !it.outputPath.isNullOrBlank()
} == true

private fun DownloadTask?.isUnavailableForRedownload(): Boolean = isDownloadedFileReady() ||
    this?.status?.let { it in setOf(
        DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING,
        DownloadStatus.PAUSED, DownloadStatus.PACKAGING, DownloadStatus.VERIFYING,
    ) } == true

private fun DownloadTask?.downloadStatusLabel(): String? = when {
    isDownloadedFileReady() -> "已下载"
    this?.status?.let { it in setOf(DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING,
        DownloadStatus.PAUSED, DownloadStatus.PACKAGING, DownloadStatus.VERIFYING) } == true -> "下载中"
    else -> null
}

private fun chapterDownloadItemForReadId(chapter: Chapter): String =
    chapter.volumeId?.value ?: chapter.id.value
