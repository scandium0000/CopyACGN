package com.copyacgn.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.MangaPage
import com.copyacgn.domain.model.MangaReadMode
import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.NovelReadMode
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReaderPalette
import com.copyacgn.domain.model.ReaderPreferences
import com.copyacgn.ui.reader.ChineseConverter
import com.copyacgn.ui.reader.LocalGlobalTraditionalToSimplified
import com.copyacgn.ui.reader.LocalReaderImmersiveSystemUi
import com.copyacgn.ui.reader.displaySourceText
import com.copyacgn.ui.reader.MangaZoomState
import com.copyacgn.ui.reader.MangaGestureTracker
import com.copyacgn.ui.reader.NovelPageBlock
import com.copyacgn.ui.reader.NovelPageSlice
import com.copyacgn.ui.reader.NovelPaginator
import com.copyacgn.ui.state.ReaderController
import com.copyacgn.ui.state.ReaderSessionState
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(
    controller: ReaderController,
    contentType: ContentType,
    sectionId: String,
    workTitle: String,
    onBack: () -> Unit,
) {
    val state by controller.state.collectAsState()
    val preferences by controller.preferences.collectAsState()
    // Keep the active chapter/volume in the navigation entry's saved state. This matters when
    // the user advances to another section and Android later recreates the process.
    var activeSectionId by rememberSaveable(contentType, sectionId) { mutableStateOf(sectionId) }

    LaunchedEffect(contentType, activeSectionId) {
        when (contentType) {
            ContentType.MANGA -> controller.openMangaChapter(activeSectionId)
            ContentType.LIGHT_NOVEL -> controller.openNovelVolume(activeSectionId)
            ContentType.ANIME -> Unit
        }
    }

    // A delegated property cannot be smart-cast reliably; capture each nullable payload once.
    val mangaChapter = state.mangaChapter
    val novelVolume = state.novelVolume

    when {
        state.isLoading -> ReaderLoadingScreen(workTitle, onBack)
        state.errorMessage != null -> ReaderErrorScreen(workTitle, state.errorMessage!!, onBack) {
            val retrySectionId = state.requestedSectionId ?: activeSectionId
            when (contentType) {
                ContentType.MANGA -> controller.openMangaChapter(retrySectionId)
                ContentType.LIGHT_NOVEL -> controller.openNovelVolume(retrySectionId)
                ContentType.ANIME -> Unit
            }
        }
        contentType == ContentType.MANGA && mangaChapter != null -> MangaReaderScreen(
            controller = controller,
            state = state,
            chapter = mangaChapter,
            workTitle = workTitle,
            preferences = preferences,
            onBack = onBack,
            onOpenSection = { activeSectionId = it },
        )
        contentType == ContentType.LIGHT_NOVEL && novelVolume != null -> NovelReaderScreen(
            controller = controller,
            state = state,
            workTitle = workTitle,
            preferences = preferences,
            onBack = onBack,
            onOpenSection = { activeSectionId = it },
        )
        else -> ReaderErrorScreen(workTitle, "当前内容类型暂不支持阅读。", onBack) {}
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderLoadingScreen(title: String, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
        )
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderErrorScreen(title: String, message: String, onBack: () -> Unit, onRetry: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
        )
    }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(message, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MangaReaderScreen(
    controller: ReaderController,
    state: ReaderSessionState,
    chapter: MangaChapterContent,
    workTitle: String,
    preferences: ReaderPreferences,
    onBack: () -> Unit,
    onOpenSection: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val saved = state.progress?.payload as? ProgressPayload.Manga
    val savedPage = saved?.takeIf { it.chapterId.value == chapter.chapterId.value }
    val initialPage = chapter.pages.indexOfFirst { it.id == savedPage?.pageId }
        .takeIf { it >= 0 } ?: (savedPage?.pageIndex ?: 0).coerceIn(0, chapter.pages.lastIndex)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { chapter.pages.size })
    val listState = rememberLazyListState()
    val zoomStates = remember(chapter.chapterId) { mutableStateMapOf<String, MangaZoomState>() }
    val loadedPageIds = remember(chapter.chapterId) { mutableStateMapOf<String, Boolean>() }
    val latestMangaProgress = remember(chapter.chapterId) { mutableStateOf<ProgressPayload.Manga?>(null) }
    var readerViewportSize by remember(chapter.chapterId) { mutableStateOf(IntSize.Zero) }
    // A saved zoom only locks list paging after that image has successfully loaded. If loading
    // fails, the reader must remain navigable instead of trapping the user on a blank page.
    var zoomedPageId by remember(chapter.chapterId) { mutableStateOf<String?>(null) }
    var positionRestored by remember(
        chapter.chapterId,
        preferences.mangaReadMode == MangaReadMode.LONG_STRIP,
        readerViewportSize,
    ) { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showZoomHint by remember { mutableStateOf(true) }
    var readerChromeVisible by rememberSaveable(chapter.chapterId) { mutableStateOf(false) }
    val setImmersiveSystemUi = LocalReaderImmersiveSystemUi.current
    // Reading always starts in immersive mode; the HUD is an overlay state, not a layout mode.
    SideEffect { setImmersiveSystemUi(true) }
    DisposableEffect(setImmersiveSystemUi) {
        onDispose { setImmersiveSystemUi(false) }
    }
    val isLongStrip = preferences.mangaReadMode == MangaReadMode.LONG_STRIP
    val currentPage = if (isLongStrip) {
        val preferredPageId = zoomedPageId ?: latestMangaProgress.value?.pageId
        chapter.pages.firstOrNull { it.id == preferredPageId }?.index
            ?: chapter.pages.getOrNull(listState.firstVisibleItemIndex)?.index
            ?: initialPage
    } else pagerState.currentPage

    fun currentMangaProgress(): ProgressPayload.Manga? {
        // Do not overwrite a valid saved anchor with LazyList's default page zero while the
        // first restore (or a resize restore) is still waiting for its target image to measure.
        if (!positionRestored) return latestMangaProgress.value ?: savedPage
        val info = if (isLongStrip) {
            val preferredPageId = zoomedPageId ?: latestMangaProgress.value?.pageId
            listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == preferredPageId }
                ?: listState.layoutInfo.visibleItemsInfo.firstOrNull()
        } else null
        val page = if (isLongStrip) {
            info?.let { chapter.pages.getOrNull(it.index) }
        } else chapter.pages.getOrNull(pagerState.currentPage)
        page ?: return null
        val pageOffset = info?.let { (-it.offset).coerceAtLeast(0) } ?: 0
        val pageFraction = if (info != null && info.size > 0) {
            (-info.offset).toFloat().coerceIn(0f, info.size.toFloat()) / info.size
        } else 0f
        return ProgressPayload.Manga(
            chapterId = chapter.chapterId,
            pageId = page.id,
            pageIndex = page.index,
            scrollOffset = if (isLongStrip) pageOffset else 0,
            scrollOffsetFraction = if (isLongStrip) pageFraction else 0f,
            zoom = zoomStates[page.id]?.scale ?: 1f,
        )
    }

    fun exitMangaReader() {
        (currentMangaProgress() ?: latestMangaProgress.value)?.let(controller::saveProgress)
        onBack()
    }

    DisposableEffect(chapter.chapterId) {
        onDispose {
            (currentMangaProgress() ?: latestMangaProgress.value)?.let(controller::saveProgress)
        }
    }

    LaunchedEffect(chapter.chapterId, preferences.mangaReadMode, readerViewportSize) {
        if (readerViewportSize == IntSize.Zero) return@LaunchedEffect
        positionRestored = false
        val resumePayload = latestMangaProgress.value ?: savedPage
        val resumeIndex = chapter.pages.indexOfFirst { it.id == resumePayload?.pageId }
            .takeIf { it >= 0 } ?: (resumePayload?.pageIndex ?: initialPage).coerceIn(0, chapter.pages.lastIndex)
        if (isLongStrip) {
            val targetIndex = resumeIndex.coerceIn(0, chapter.pages.lastIndex)
            listState.scrollToItem(targetIndex)
            val fraction = resumePayload?.scrollOffsetFraction?.coerceIn(0f, 1f) ?: 0f
            val targetPageId = chapter.pages[targetIndex].id
            val measuredItemSize = if (fraction > 0f && loadedPageIds[targetPageId] != true) {
                withTimeoutOrNull(5_000) {
                    snapshotFlow {
                        val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
                        if (loadedPageIds[targetPageId] == true && visible != null && visible.size > 0) visible.size else null
                    }.first { it != null }
                }
            } else {
                listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }?.size
            }
            val restoreOffset = when {
                fraction > 0f && measuredItemSize != null -> (measuredItemSize * fraction).roundToInt()
                resumePayload != null -> resumePayload.scrollOffset
                else -> 0
            }
            if (restoreOffset > 0) listState.scrollToItem(targetIndex, restoreOffset)
        } else {
            pagerState.scrollToPage(resumeIndex)
        }
        positionRestored = true
    }

    LaunchedEffect(chapter.chapterId, preferences.mangaReadMode, listState, pagerState, positionRestored) {
        if (!positionRestored) return@LaunchedEffect
        if (isLongStrip) {
            snapshotFlow {
                val info = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                val page = info?.let { chapter.pages.getOrNull(it.index) }
                if (info == null || page == null || info.size <= 0) null
                else MangaPosition(
                    pageId = page.id,
                    pageIndex = page.index,
                    scrollOffset = listState.firstVisibleItemScrollOffset,
                    scrollOffsetFraction = (-info.offset).toFloat().coerceIn(0f, info.size.toFloat()) / info.size,
                )
            }.distinctUntilChanged().onEach { position ->
                latestMangaProgress.value = position?.let {
                    ProgressPayload.Manga(
                        chapterId = chapter.chapterId,
                        pageId = it.pageId,
                        pageIndex = it.pageIndex,
                        scrollOffset = it.scrollOffset,
                        scrollOffsetFraction = it.scrollOffsetFraction,
                        zoom = zoomStates[it.pageId]?.scale ?: 1f,
                    )
                }
            }.debounce(250).collect { position ->
                latestMangaProgress.value?.let(controller::saveProgress)
            }
        } else {
            snapshotFlow { pagerState.currentPage }.distinctUntilChanged().onEach { pageIndex ->
                val page = chapter.pages.getOrNull(pageIndex)
                latestMangaProgress.value = page?.let {
                    ProgressPayload.Manga(
                        chapterId = chapter.chapterId,
                        pageId = it.id,
                        pageIndex = it.index,
                        zoom = zoomStates[it.id]?.scale ?: 1f,
                    )
                }
            }.debounce(250).collect {
                latestMangaProgress.value?.let(controller::saveProgress)
            }
        }
    }

        Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                modifier = Modifier.graphicsLayer { alpha = if (readerChromeVisible) 1f else 0f },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f)),
                title = {
                    Column {
                        Text(displaySourceText(workTitle), maxLines = 1)
                        Text(displaySourceText(chapter.title), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                },
                navigationIcon = { IconButton(onClick = ::exitMangaReader, enabled = readerChromeVisible) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
                actions = {
                    TextButton(onClick = { showSettings = true }, enabled = readerChromeVisible) { Text("阅读设置") }
                },
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = if (readerChromeVisible) 0.62f else 0f))
                .graphicsLayer { alpha = if (readerChromeVisible) 1f else 0f }) {
                if (!isLongStrip && chapter.pages.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${currentPage + 1}", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            enabled = readerChromeVisible,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            value = currentPage.toFloat().coerceIn(0f, chapter.pages.lastIndex.toFloat()),
                            onValueChange = { target -> scope.launch { pagerState.scrollToPage(target.roundToInt()) } },
                            valueRange = 0f..chapter.pages.lastIndex.toFloat(),
                        )
                        Text("${chapter.pages.size}", style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    LinearProgressIndicator(
                        progress = { (currentPage + 1).toFloat() / chapter.pages.size.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            (currentMangaProgress() ?: latestMangaProgress.value)?.let(controller::saveProgress)
                            chapter.previousChapterId?.let { onOpenSection(it.value) }
                        },
                        enabled = readerChromeVisible && chapter.previousChapterId != null,
                    ) { Text("上一话") }
                    Text("${currentPage + 1} / ${chapter.pages.size}", style = MaterialTheme.typography.labelMedium)
                    TextButton(
                        onClick = {
                            (currentMangaProgress() ?: latestMangaProgress.value)?.let(controller::saveProgress)
                            chapter.nextChapterId?.let { onOpenSection(it.value) }
                        },
                        enabled = readerChromeVisible && chapter.nextChapterId != null,
                    ) { Text("下一话") }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).background(Color.Black)
                .onSizeChanged { readerViewportSize = it },
        ) {
            if (isLongStrip) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = zoomedPageId == null,
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(chapter.pages, key = { it.id }) { page ->
                        val zoomState = zoomStates.getOrPut(page.id) {
                            MangaZoomState().apply {
                                if (savedPage?.pageId == page.id) restoreScale(savedPage.zoom)
                            }
                        }
                        val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == page.id }
                        val itemVisibleTop = visibleItem?.let {
                            (-it.offset).toFloat().coerceIn(0f, it.size.toFloat())
                        } ?: 0f
                        val itemVisibleBottom = visibleItem?.let {
                            (readerViewportSize.height - it.offset).toFloat().coerceIn(itemVisibleTop, it.size.toFloat())
                        } ?: 0f
                        SideEffect {
                            zoomState.updateLongStripViewport(readerViewportSize, itemVisibleTop, itemVisibleBottom)
                        }
                        ZoomableMangaImage(
                            page = page,
                            zoomState = zoomState,
                            longStrip = true,
                            onScaleChanged = { active -> zoomedPageId = if (active) page.id else null },
                            onZoomCommitted = { scale ->
                                val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == page.id }
                                val offset = info?.let { (-it.offset).coerceAtLeast(0) } ?: 0
                                val fraction = if (info != null && info.size > 0) {
                                    (-info.offset).toFloat().coerceIn(0f, info.size.toFloat()) / info.size
                                } else 0f
                                val updated = ProgressPayload.Manga(
                                    chapterId = chapter.chapterId,
                                    pageId = page.id,
                                    pageIndex = page.index,
                                    scrollOffset = offset,
                                    scrollOffsetFraction = fraction,
                                    zoom = scale,
                                )
                                latestMangaProgress.value = updated
                                controller.saveProgress(updated)
                            },
                            onImageReady = {
                                loadedPageIds[page.id] = true
                                if (savedPage?.pageId == page.id && (zoomStates[page.id]?.scale ?: 1f) > 1.01f) {
                                    zoomedPageId = page.id
                                }
                            },
                            onTap = { readerChromeVisible = !readerChromeVisible },
                        )
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    reverseLayout = preferences.mangaReadMode == MangaReadMode.PAGE_RIGHT_TO_LEFT,
                    userScrollEnabled = zoomedPageId == null,
                    key = { index -> chapter.pages[index].id },
                ) { pageIndex ->
                    val page = chapter.pages[pageIndex]
                    val zoomState = zoomStates.getOrPut(page.id) {
                        MangaZoomState().apply {
                            if (savedPage?.pageId == page.id) restoreScale(savedPage.zoom)
                        }
                    }
                    ZoomableMangaImage(
                        page = page,
                        zoomState = zoomState,
                        longStrip = false,
                        onScaleChanged = { active -> zoomedPageId = if (active) page.id else null },
                        onZoomCommitted = { scale ->
                            val updated = ProgressPayload.Manga(
                                chapterId = chapter.chapterId,
                                pageId = page.id,
                                pageIndex = page.index,
                                zoom = scale,
                            )
                            latestMangaProgress.value = updated
                            controller.saveProgress(updated)
                        },
                        onImageReady = {
                            loadedPageIds[page.id] = true
                            if (savedPage?.pageId == page.id && (zoomStates[page.id]?.scale ?: 1f) > 1.01f) {
                                zoomedPageId = page.id
                            }
                        },
                        onTap = { tap ->
                            if (zoomState.scale > 1.01f) {
                                if (tap.y < readerViewportSize.height * 0.18f) {
                                    readerChromeVisible = !readerChromeVisible
                                }
                            } else {
                                val rightToLeft = preferences.mangaReadMode == MangaReadMode.PAGE_RIGHT_TO_LEFT
                                when {
                                    tap.x < 0.30f -> {
                                        val delta = if (rightToLeft) 1 else -1
                                        scope.launch {
                                            pagerState.animateScrollToPage((pageIndex + delta).coerceIn(0, chapter.pages.lastIndex))
                                        }
                                    }
                                    tap.x > 0.70f -> {
                                        val delta = if (rightToLeft) -1 else 1
                                        scope.launch {
                                            pagerState.animateScrollToPage((pageIndex + delta).coerceIn(0, chapter.pages.lastIndex))
                                        }
                                    }
                                    else -> readerChromeVisible = !readerChromeVisible
                                }
                            }
                        },
                    )
                }
            }

            if (readerChromeVisible && showZoomHint && zoomedPageId == null) {
                Row(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.68f)).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("双指缩放 · 双击放大/复位", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(10.dp))
                    TextButton(onClick = { showZoomHint = false }) { Text("隐藏提示", color = Color.White) }
                }
            }
        }
    }

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("漫画阅读方式", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                MangaReadMode.entries.forEach { mode ->
                    FilterChip(
                        selected = preferences.mangaReadMode == mode,
                        onClick = {
                            currentMangaProgress()?.let { progress ->
                                latestMangaProgress.value = progress
                                controller.saveProgress(progress)
                            }
                            controller.updatePreferences { it.copy(mangaReadMode = mode) }
                        },
                        label = { Text(mode.label()) },
                    )
                }
                Text("缩放说明：双指捏合缩放，放大后单指拖动；双击可放大或复位。", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

private data class MangaPosition(
    val pageId: String,
    val pageIndex: Int,
    val scrollOffset: Int,
    val scrollOffsetFraction: Float,
)

private fun MangaReadMode.label(): String = when (this) {
    MangaReadMode.LONG_STRIP -> "纵向连续"
    MangaReadMode.PAGE_LEFT_TO_RIGHT -> "横向翻页 · 左至右"
    MangaReadMode.PAGE_RIGHT_TO_LEFT -> "横向翻页 · 右至左"
}

@Composable
private fun ZoomableMangaImage(
    page: MangaPage,
    zoomState: MangaZoomState,
    longStrip: Boolean,
    onScaleChanged: (Boolean) -> Unit,
    onZoomCommitted: (Float) -> Unit,
    onImageReady: () -> Unit,
    onTap: (Offset) -> Unit,
) {
    var imageLoading by remember(page.id) { mutableStateOf(true) }
    var imageFailed by remember(page.id) { mutableStateOf(false) }
    val imageModifier = if (longStrip) Modifier.fillMaxWidth() else Modifier.fillMaxSize()
    Box(
        modifier = (if (longStrip) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
            .then(if (longStrip) Modifier else Modifier.clipToBounds())
            .onSizeChanged { size ->
                zoomState.updateLayerSize(size)
                if (!longStrip) zoomState.updateViewport(size)
            }
            .pointerInput(page.id, zoomState) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val startingScale = zoomState.scale
                    val gestureTracker = MangaGestureTracker()
                    var consumedTransformGesture = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        val centroid = centroidOf(pressed)
                        val span = averageSpan(pressed, centroid)
                        val isTransformGesture =
                            pressed.size >= 2 || zoomState.scale > 1.01f || consumedTransformGesture

                        // A 2->1 or 1->2 pointer transition only resets the centroid/span baseline.
                        // The centroid jump must not be applied as an image pan.
                        gestureTracker.update(zoomState, pressed.size, centroid, span)

                        // Keep the transition event consumed too, otherwise LazyColumn may take
                        // the remaining finger as a scroll exactly as the pinch is released.
                        if (isTransformGesture) {
                            consumedTransformGesture = true
                            pressed.forEach { it.consume() }
                        }
                    }
                    onScaleChanged(zoomState.scale > 1.01f)
                    if (kotlin.math.abs(zoomState.scale - startingScale) > 0.01f) {
                        onZoomCommitted(zoomState.scale)
                    }
                }
            }
            .pointerInput(page.id, zoomState) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val startingScale = zoomState.scale
                        zoomState.toggleDoubleTap(tapOffset)
                        onScaleChanged(zoomState.scale > 1.01f)
                        if (kotlin.math.abs(zoomState.scale - startingScale) > 0.01f) {
                            onZoomCommitted(zoomState.scale)
                        }
                    },
                    onTap = onTap,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (imageLoading) {
            Box(Modifier.fillMaxWidth().heightIn(min = if (longStrip) 240.dp else 0.dp).align(Alignment.Center), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
            }
        }
        if (imageFailed) {
            Text("第 ${page.index + 1} 页加载失败", modifier = Modifier.align(Alignment.Center).padding(12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
        }
        AsyncImage(
            model = page.imageUrl,
            contentDescription = "${page.index + 1} 页",
            contentScale = if (longStrip) ContentScale.FillWidth else ContentScale.Fit,
            onLoading = { imageLoading = true; imageFailed = false },
            onError = { imageLoading = false; imageFailed = true },
            onSuccess = { result ->
                imageLoading = false
                imageFailed = false
                val size = result.painter.intrinsicSize
                zoomState.updateImageSize(Size(size.width, size.height))
                onImageReady()
            },
            modifier = imageModifier.graphicsLayer(
                scaleX = zoomState.scale,
                scaleY = zoomState.scale,
                transformOrigin = zoomState.transformOrigin,
                translationX = zoomState.offset.x,
                translationY = zoomState.offset.y,
            ),
        )
    }
}

private fun centroidOf(changes: List<PointerInputChange>): Offset {
    if (changes.isEmpty()) return Offset.Zero
    return Offset(
        x = changes.sumOf { it.position.x.toDouble() }.toFloat() / changes.size,
        y = changes.sumOf { it.position.y.toDouble() }.toFloat() / changes.size,
    )
}

private fun averageSpan(changes: List<PointerInputChange>, centroid: Offset): Float {
    if (changes.size < 2) return 0f
    return changes.sumOf { change ->
        val dx = (change.position.x - centroid.x).toDouble()
        val dy = (change.position.y - centroid.y).toDouble()
        kotlin.math.sqrt(dx * dx + dy * dy)
    }.toFloat() / changes.size
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NovelReaderScreen(
    controller: ReaderController,
    state: ReaderSessionState,
    workTitle: String,
    preferences: ReaderPreferences,
    onBack: () -> Unit,
    onOpenSection: (String) -> Unit,
) {
    val volume = state.novelVolume ?: return
    val globalTraditionalToSimplified = LocalGlobalTraditionalToSimplified.current
    val displayBlocks = remember(volume.blocks, globalTraditionalToSimplified) {
        if (!globalTraditionalToSimplified) volume.blocks else volume.blocks.map { block ->
            when (block) {
                is NovelContentBlock.Heading -> block.copy(
                    title = ChineseConverter.toSimplified(block.title, preserveUtf16Length = true),
                )
                is NovelContentBlock.Paragraph -> block.copy(
                    text = ChineseConverter.toSimplified(block.text, preserveUtf16Length = true),
                )
                is NovelContentBlock.Illustration -> block.copy(
                    caption = ChineseConverter.toSimplified(block.caption, preserveUtf16Length = true),
                )
            }
        }
    }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val textColor = paletteText(preferences.palette)
    val pageColor = paletteBackground(preferences.palette)
    val fontFamily = if (preferences.useSerifFont) FontFamily.Serif else FontFamily.SansSerif
    val paragraphStyle = TextStyle(
        color = textColor,
        fontFamily = fontFamily,
        fontSize = preferences.novelFontSizeSp.sp,
        lineHeight = (preferences.novelFontSizeSp * preferences.novelLineHeightMultiplier).sp,
        fontWeight = FontWeight.Normal,
    )
    val headingStyle = paragraphStyle.copy(
        fontSize = (preferences.novelFontSizeSp + 4f).sp,
        lineHeight = (preferences.novelFontSizeSp + 4f).times(1.45f).sp,
        fontWeight = FontWeight.Bold,
    )
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val saved = state.progress?.payload as? ProgressPayload.Novel
    var showSettings by remember { mutableStateOf(false) }
    var showContents by remember { mutableStateOf(false) }
    var previewImage by remember { mutableStateOf<String?>(null) }
    var readerChromeVisible by rememberSaveable(volume.volumeId) { mutableStateOf(false) }
    val setImmersiveSystemUi = LocalReaderImmersiveSystemUi.current
    // Keep a single immersive canvas; HUD visibility never changes pagination dimensions.
    SideEffect { setImmersiveSystemUi(true) }
    DisposableEffect(setImmersiveSystemUi) {
        onDispose { setImmersiveSystemUi(false) }
    }
    var currentNovelProgress by remember(volume.volumeId) { mutableStateOf<ProgressPayload.Novel?>(null) }
    val resume = (currentNovelProgress ?: saved)?.takeIf { it.volumeId == volume.volumeId }

    fun exitNovelReader() {
        currentNovelProgress?.let(controller::saveProgress)
        onBack()
    }

    // Also cover Android system-back and navigation-driven disposal, not only the toolbar button.
    DisposableEffect(volume.volumeId) {
        onDispose { currentNovelProgress?.let(controller::saveProgress) }
    }

    Scaffold(
        containerColor = pageColor,
        topBar = {
            TopAppBar(
                modifier = Modifier.graphicsLayer { alpha = if (readerChromeVisible) 1f else 0f },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor.copy(alpha = 0.62f)),
                title = {
                    Column {
                        Text(displaySourceText(workTitle), maxLines = 1, color = textColor)
                        Text(displaySourceText(volume.title), style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.7f), maxLines = 1)
                    }
                },
                navigationIcon = { IconButton(onClick = ::exitNovelReader, enabled = readerChromeVisible) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = textColor) } },
                actions = {
                    TextButton(onClick = { showContents = true }, enabled = readerChromeVisible) { Text("目录", color = textColor) }
                    TextButton(onClick = { showSettings = true }, enabled = readerChromeVisible) { Text("排版", color = textColor) }
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                    .graphicsLayer { alpha = if (readerChromeVisible) 1f else 0f }
                    .background(pageColor.copy(alpha = 0.62f)).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        currentNovelProgress?.let(controller::saveProgress)
                        volume.previousVolumeId?.let { onOpenSection(it.value) }
                    },
                    enabled = readerChromeVisible && volume.previousVolumeId != null,
                ) { Text("上一卷", color = textColor) }
                Text(
                    when (preferences.novelReadMode) {
                        NovelReadMode.SCROLL -> "滚动阅读"
                        NovelReadMode.PAGE_LEFT_TO_RIGHT, NovelReadMode.PAGE_RIGHT_TO_LEFT -> "分页阅读"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = textColor,
                )
                TextButton(
                    onClick = {
                        currentNovelProgress?.let(controller::saveProgress)
                        volume.nextVolumeId?.let { onOpenSection(it.value) }
                    },
                    enabled = readerChromeVisible && volume.nextVolumeId != null,
                ) { Text("下一卷", color = textColor) }
            }
        },
    ) { scaffoldPadding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(scaffoldPadding).background(pageColor)
                .pointerInput(readerChromeVisible) {
                    detectTapGestures(onTap = { readerChromeVisible = !readerChromeVisible })
                },
        ) {
            // The page counter is a real, fixed-height layout sibling, not a guessed overlay.
            // The paginator receives the exact remaining height after this bar and page insets.
            val pageMode = preferences.novelReadMode != NovelReadMode.SCROLL
            // The page counter reserves the same space while hidden, so the paginator never
            // changes its page count merely because the reader HUD was toggled.
            val pageControlHeight = 44.dp
            val contentWidthPx = with(density) {
                (maxWidth - preferences.novelHorizontalPaddingDp.dp * 2).toPx().roundToInt().coerceAtLeast(1)
            }
            val contentHeightPx = with(density) {
                (maxHeight - pageControlHeight - preferences.novelVerticalPaddingDp.dp * 2)
                    .toPx().roundToInt().coerceAtLeast(1)
            }
            val headingSpacingPx = with(density) { 8.dp.toPx() }
            val paragraphSpacingPx = with(density) { preferences.novelParagraphSpacingDp.dp.toPx() }
            val pages = remember(
                displayBlocks,
                contentWidthPx,
                contentHeightPx,
                paragraphStyle,
                headingStyle,
                paragraphSpacingPx,
                headingSpacingPx,
                textMeasurer,
            ) {
                NovelPaginator.paginate(
                    blocks = displayBlocks,
                    contentWidthPx = contentWidthPx,
                    contentHeightPx = contentHeightPx,
                    textMeasurer = textMeasurer,
                    paragraphStyle = paragraphStyle,
                    headingStyle = headingStyle,
                    paragraphSpacingPx = paragraphSpacingPx,
                    headingSpacingPx = headingSpacingPx,
                )
            }
            // Scroll restoration must wait for fresh TextLayoutResults after width/font changes.
            val layoutByAnchor = remember(
                volume.volumeId,
                preferences.convertTraditionalToSimplified,
                contentWidthPx,
                preferences.novelFontSizeSp,
                preferences.novelLineHeightMultiplier,
                preferences.novelHorizontalPaddingDp,
                preferences.useSerifFont,
            ) { mutableStateMapOf<String, TextLayoutResult>() }
            var positionRestored by remember(
                volume.volumeId,
                preferences.convertTraditionalToSimplified,
                preferences.novelReadMode,
                contentWidthPx,
                contentHeightPx,
                preferences.novelFontSizeSp,
                preferences.novelLineHeightMultiplier,
                preferences.novelHorizontalPaddingDp,
                preferences.novelVerticalPaddingDp,
                preferences.novelParagraphSpacingDp,
                preferences.useSerifFont,
            ) { mutableStateOf(false) }
            val resumeAnchor = resume?.contentAnchor.orEmpty()
            val initialPage = NovelPaginator.findPageIndexForPosition(
                pages = pages,
                anchor = resumeAnchor,
                characterOffset = resume?.characterOffset ?: 0,
            )
            val pagerState = rememberPagerState(
                initialPage = initialPage.coerceAtLeast(0),
                pageCount = { pages.size.coerceAtLeast(1) },
            )
            val listState = rememberLazyListState()

            LaunchedEffect(
                volume.volumeId,
                preferences.novelReadMode,
                preferences.novelFontSizeSp,
                preferences.novelLineHeightMultiplier,
                preferences.novelHorizontalPaddingDp,
                preferences.novelVerticalPaddingDp,
                preferences.useSerifFont,
                contentWidthPx,
                contentHeightPx,
                paragraphSpacingPx,
                headingSpacingPx,
                pages,
            ) {
                positionRestored = false
                if (preferences.novelReadMode == NovelReadMode.SCROLL) {
                    val anchorIndex = volume.blocks.indexOfFirst { it.anchor == resumeAnchor }
                    val fallbackIndex = if (resume != null) {
                        volume.blocks.indexOfLast { it.characterOffset <= resume.characterOffset }.coerceAtLeast(0)
                    } else 0
                    val targetIndex = if (anchorIndex >= 0) anchorIndex else fallbackIndex
                    listState.scrollToItem(targetIndex)
                    val targetBlock = volume.blocks.getOrNull(targetIndex)
                    val paragraph = targetBlock as? NovelContentBlock.Paragraph
                    val resumeFallsInsideParagraph = paragraph != null && resume != null &&
                        resume.characterOffset >= paragraph.characterOffset &&
                        resume.characterOffset <= paragraph.characterOffset + paragraph.text.length
                    if (paragraph != null && resume != null && resumeFallsInsideParagraph &&
                        resume.characterOffset > paragraph.characterOffset
                    ) {
                        val layout = snapshotFlow { layoutByAnchor[paragraph.anchor] }.first { it != null }
                            ?: return@LaunchedEffect
                        val localOffset = (resume.characterOffset - paragraph.characterOffset)
                            .coerceIn(0, paragraph.text.length)
                        val line = layout.getLineForOffset(localOffset)
                        listState.scrollToItem(targetIndex, layout.getLineTop(line).roundToInt())
                    } else if (paragraph == null && anchorIndex >= 0 && resume != null && resume.scrollPosition > 0) {
                        val offsetPx = with(density) { resume.scrollPosition.dp.roundToPx() }
                        listState.scrollToItem(targetIndex, offsetPx)
                    }
                } else {
                    pagerState.scrollToPage(initialPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
                }
                positionRestored = true
            }

            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when {
                        volume.isLocked -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("本卷暂不可阅读。", color = textColor)
                        }
                        volume.blocks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("本卷没有可显示的正文内容。", color = textColor)
                        }
                        pageMode && pages.isEmpty() -> Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text("当前正文没有可分页的文本。", color = textColor)
                            TextButton(onClick = {
                                controller.updatePreferences { it.copy(novelReadMode = NovelReadMode.SCROLL) }
                            }) { Text("切换为连续滚动", color = textColor) }
                        }
                        preferences.novelReadMode == NovelReadMode.SCROLL -> {
                            LaunchedEffect(volume.volumeId, listState, preferences.novelReadMode, positionRestored) {
                                if (!positionRestored) return@LaunchedEffect
                                snapshotFlow {
                                    val index = listState.firstVisibleItemIndex
                                    val block = volume.blocks.getOrNull(index)
                                    if (block == null) null else {
                                        val localOffset = when (block) {
                                            is NovelContentBlock.Paragraph -> layoutByAnchor[block.anchor]?.let { layout ->
                                                val line = layout.getLineForVerticalPosition(listState.firstVisibleItemScrollOffset.toFloat())
                                                layout.getLineStart(line)
                                            } ?: 0
                                            else -> 0
                                        }
                                        ScrollNovelPosition(
                                            anchor = block.anchor,
                                            characterOffset = block.characterOffset + localOffset,
                                            scrollPositionDp = with(density) {
                                                listState.firstVisibleItemScrollOffset.toDp().value.roundToInt()
                                            },
                                        )
                                    }
                                }.distinctUntilChanged().onEach { position ->
                                    currentNovelProgress = position?.let {
                                        ProgressPayload.Novel(
                                            chapterId = ChapterId("volume-${volume.volumeId.value}"),
                                            volumeId = volume.volumeId,
                                            contentAnchor = it.anchor,
                                            characterOffset = it.characterOffset,
                                            scrollPosition = it.scrollPositionDp,
                                        )
                                    }
                                }.debounce(250).collect { position ->
                                    if (position != null) {
                                        controller.saveProgress(
                                            ProgressPayload.Novel(
                                                chapterId = ChapterId("volume-${volume.volumeId.value}"),
                                                volumeId = volume.volumeId,
                                                contentAnchor = position.anchor,
                                                characterOffset = position.characterOffset,
                                                scrollPosition = position.scrollPositionDp,
                                            ),
                                        )
                                    }
                                }
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    horizontal = preferences.novelHorizontalPaddingDp.dp,
                                    vertical = preferences.novelVerticalPaddingDp.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                items(displayBlocks, key = { it.anchor }) { block ->
                                    NovelBlockView(
                                        block = block,
                                        paragraphStyle = paragraphStyle,
                                        headingStyle = headingStyle,
                                        paragraphSpacing = preferences.novelParagraphSpacingDp.dp,
                                        onTextLayout = { layout -> layoutByAnchor[block.anchor] = layout },
                                        onImageClick = { previewImage = it },
                                    )
                                }
                            }
                        }
                        else -> {
                            LaunchedEffect(volume.volumeId, pagerState, pages.size, preferences.novelReadMode, positionRestored) {
                                if (!positionRestored) return@LaunchedEffect
                                snapshotFlow { pagerState.currentPage }.distinctUntilChanged().onEach { pageIndex ->
                                    val page = pages.getOrNull(pageIndex)
                                    currentNovelProgress = page?.takeIf { it.firstAnchor.isNotBlank() }?.let {
                                        ProgressPayload.Novel(
                                            chapterId = ChapterId("volume-${volume.volumeId.value}"),
                                            volumeId = volume.volumeId,
                                            contentAnchor = it.firstAnchor,
                                            characterOffset = it.firstCharacterOffset,
                                        )
                                    }
                                }.debounce(250).collect {
                                    currentNovelProgress?.let(controller::saveProgress)
                                }
                            }
                            if (pages.isNotEmpty()) {
                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier.fillMaxSize(),
                                    reverseLayout = preferences.novelReadMode == NovelReadMode.PAGE_RIGHT_TO_LEFT,
                                ) { pageIndex ->
                                    NovelPageView(
                                        page = pages[pageIndex],
                                        paragraphStyle = paragraphStyle,
                                        headingStyle = headingStyle,
                                        horizontalPadding = preferences.novelHorizontalPaddingDp.dp,
                                        verticalPadding = preferences.novelVerticalPaddingDp.dp,
                                        paragraphSpacing = preferences.novelParagraphSpacingDp.dp,
                                        headingSpacing = 8.dp,
                                        background = pageColor,
                                        textColor = textColor,
                                        onImageClick = { previewImage = it },
                                    )
                                }
                            }
                        }
                    }
                }

                if (pageMode && !volume.isLocked && volume.blocks.isNotEmpty() && pages.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(pageControlHeight)
                            .graphicsLayer { alpha = if (readerChromeVisible) 1f else 0f }
                            .background(pageColor.copy(alpha = 0.62f)).padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${pagerState.currentPage + 1}", color = textColor, style = MaterialTheme.typography.labelSmall)
                        Slider(
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            value = pagerState.currentPage.toFloat().coerceIn(0f, (pages.lastIndex).coerceAtLeast(0).toFloat()),
                            onValueChange = { target -> scope.launch { pagerState.scrollToPage(target.roundToInt().coerceIn(0, (pages.lastIndex).coerceAtLeast(0))) } },
                            valueRange = 0f..(pages.lastIndex).coerceAtLeast(0).toFloat(),
                            enabled = readerChromeVisible && pages.size > 1,
                        )
                        Text("${pages.size.coerceAtLeast(1)}", color = textColor, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (showContents) {
                ModalBottomSheet(onDismissRequest = { showContents = false }) {
                    Text("卷内目录", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                        displayBlocks.filterIsInstance<NovelContentBlock.Heading>().forEach { heading ->
                            ListItem(
                                headlineContent = { Text(heading.title) },
                                modifier = Modifier.clickable {
                                    showContents = false
                                    if (preferences.novelReadMode == NovelReadMode.SCROLL) {
                                        val index = volume.blocks.indexOfFirst { it.anchor == heading.anchor }
                                        if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                                    } else {
                                        val target = NovelPaginator.findPageIndexForPosition(pages, heading.anchor, heading.characterOffset)
                                        if (pages.isNotEmpty()) scope.launch {
                                            pagerState.animateScrollToPage(target.coerceIn(0, pages.lastIndex))
                                        }
                                    }
                                },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        ReaderPreferencesSheet(
            preferences = preferences,
            onUpdate = { transform ->
                currentNovelProgress?.let(controller::saveProgress)
                controller.updatePreferences(transform)
            },
            onDismiss = { showSettings = false },
        )
    }
    previewImage?.let { url ->
        ImagePreviewDialog(url = url, onDismiss = { previewImage = null })
    }
}

private data class ScrollNovelPosition(
    val anchor: String,
    val characterOffset: Int,
    val scrollPositionDp: Int,
)

@Composable
private fun NovelBlockView(
    block: NovelContentBlock,
    paragraphStyle: TextStyle,
    headingStyle: TextStyle,
    paragraphSpacing: androidx.compose.ui.unit.Dp,
    onTextLayout: (TextLayoutResult) -> Unit,
    onImageClick: (String) -> Unit,
) {
    when (block) {
        is NovelContentBlock.Heading -> Text(
            text = block.title,
            style = headingStyle,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            onTextLayout = onTextLayout,
        )
        is NovelContentBlock.Paragraph -> {
            Text(
                text = block.text,
                style = paragraphStyle.copy(textIndent = TextIndent(firstLine = paragraphStyle.fontSize * 2f)),
                modifier = Modifier.fillMaxWidth(),
                onTextLayout = onTextLayout,
            )
            Spacer(Modifier.height(paragraphSpacing))
        }
        is NovelContentBlock.Illustration -> {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(
                    model = block.imageUrl,
                    contentDescription = block.caption.ifBlank { "轻小说插图" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).clickable { onImageClick(block.imageUrl) },
                )
                if (block.caption.isNotBlank()) {
                    Text(block.caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NovelPageView(
    page: NovelPageSlice,
    paragraphStyle: TextStyle,
    headingStyle: TextStyle,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    verticalPadding: androidx.compose.ui.unit.Dp,
    paragraphSpacing: androidx.compose.ui.unit.Dp,
    headingSpacing: androidx.compose.ui.unit.Dp,
    background: Color,
    textColor: Color,
    onImageClick: (String) -> Unit,
) {
    val illustration = page.blocks.singleOrNull() as? NovelPageBlock.Illustration
    if (illustration != null) {
        Box(Modifier.fillMaxSize().background(background).padding(horizontalPadding, verticalPadding), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = illustration.source.imageUrl,
                contentDescription = illustration.source.caption.ifBlank { "轻小说插图" },
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().clickable { onImageClick(illustration.source.imageUrl) },
            )
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().background(background)
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            verticalArrangement = Arrangement.Top,
        ) {
            page.blocks.forEach { item ->
                when (item) {
                    is NovelPageBlock.Heading -> {
                        Text(
                            text = item.source.title,
                            style = headingStyle.copy(color = textColor),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(headingSpacing))
                    }
                    is NovelPageBlock.Paragraph -> {
                        Text(
                            text = item.text,
                            style = paragraphStyle.copy(
                                color = textColor,
                                textIndent = TextIndent(firstLine = if (item.isParagraphStart) paragraphStyle.fontSize * 2f else 0.sp),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (item.hasTrailingSpacing) Spacer(Modifier.height(paragraphSpacing))
                    }
                    is NovelPageBlock.Illustration -> AsyncImage(
                        model = item.source.imageUrl,
                        contentDescription = item.source.caption.ifBlank { "轻小说插图" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().clickable { onImageClick(item.source.imageUrl) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderPreferencesSheet(
    preferences: ReaderPreferences,
    onUpdate: ((ReaderPreferences) -> ReaderPreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        // Bound the sheet content to the available height and let the content scroll.
        // This keeps every setting reachable on compact phones instead of clipping the bottom.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("阅读排版", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("翻页方式", style = MaterialTheme.typography.labelLarge)
            NovelReadMode.entries.forEach { mode ->
                FilterChip(
                    selected = preferences.novelReadMode == mode,
                    onClick = { onUpdate { it.copy(novelReadMode = mode) } },
                    label = { Text(mode.label()) },
                )
            }
            Text("字号 ${preferences.novelFontSizeSp.toInt()}sp")
            Slider(
                value = preferences.novelFontSizeSp,
                onValueChange = { size -> onUpdate { it.copy(novelFontSizeSp = size) } },
                valueRange = 14f..30f,
            )
            Text("行距 ${(preferences.novelLineHeightMultiplier * 100f).roundToInt() / 100f}")
            Slider(
                value = preferences.novelLineHeightMultiplier,
                onValueChange = { value -> onUpdate { it.copy(novelLineHeightMultiplier = value) } },
                valueRange = 1.25f..2.2f,
            )
            Text("左右边距 ${preferences.novelHorizontalPaddingDp.toInt()}dp")
            Slider(
                value = preferences.novelHorizontalPaddingDp,
                onValueChange = { value -> onUpdate { it.copy(novelHorizontalPaddingDp = value) } },
                valueRange = 10f..40f,
            )
            Text("上下边距 ${preferences.novelVerticalPaddingDp.toInt()}dp")
            Slider(
                value = preferences.novelVerticalPaddingDp,
                onValueChange = { value -> onUpdate { it.copy(novelVerticalPaddingDp = value) } },
                valueRange = 8f..32f,
            )
            Text("段落间距 ${preferences.novelParagraphSpacingDp.toInt()}dp")
            Slider(
                value = preferences.novelParagraphSpacingDp,
                onValueChange = { value -> onUpdate { it.copy(novelParagraphSpacingDp = value) } },
                valueRange = 0f..24f,
            )
            Text("阅读背景", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReaderPalette.entries.forEach { palette ->
                    Surface(
                        onClick = { onUpdate { it.copy(palette = palette) } },
                        modifier = Modifier.size(48.dp),
                        shape = CircleShape,
                        color = paletteBackground(palette),
                        contentColor = paletteText(palette),
                        border = if (preferences.palette == palette) {
                            BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        },
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Aa", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("使用衬线字体")
                Switch(
                    checked = preferences.useSerifFont,
                    onCheckedChange = { enabled -> onUpdate { it.copy(useSerifFont = enabled) } },
                )
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

private fun NovelReadMode.label(): String = when (this) {
    NovelReadMode.SCROLL -> "连续滚动"
    NovelReadMode.PAGE_LEFT_TO_RIGHT -> "横向翻页 · 左至右"
    NovelReadMode.PAGE_RIGHT_TO_LEFT -> "横向翻页 · 右至左"
}

private fun ReaderPalette.label(): String = when (this) {
    ReaderPalette.SYSTEM -> "系统"
    ReaderPalette.PAPER -> "纸张"
    ReaderPalette.WARM -> "暖色"
    ReaderPalette.DARK -> "深色"
    ReaderPalette.BLACK -> "纯黑"
}

@Composable
private fun paletteBackground(palette: ReaderPalette): Color = when (palette) {
    ReaderPalette.SYSTEM -> MaterialTheme.colorScheme.surface
    ReaderPalette.PAPER -> Color(0xFFF4F0E6)
    ReaderPalette.WARM -> Color(0xFFF2E3CF)
    ReaderPalette.DARK -> Color(0xFF202124)
    ReaderPalette.BLACK -> Color.Black
}

@Composable
private fun paletteText(palette: ReaderPalette): Color = when (palette) {
    ReaderPalette.SYSTEM -> MaterialTheme.colorScheme.onSurface
    ReaderPalette.PAPER -> Color(0xFF322D25)
    ReaderPalette.WARM -> Color(0xFF493729)
    ReaderPalette.DARK -> Color(0xFFE6E6E6)
    ReaderPalette.BLACK -> Color(0xFFF2F2F2)
}

@Composable
private fun ImagePreviewDialog(url: String, onDismiss: () -> Unit) {
    val zoomState = remember(url) { MangaZoomState() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black)
                .clipToBounds()
                .onSizeChanged { size -> zoomState.updateLayerSize(size); zoomState.updateViewport(size) }
                .pointerInput(url, zoomState) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val gestureTracker = MangaGestureTracker()
                        var consumedTransformGesture = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            val center = centroidOf(pressed)
                            val span = averageSpan(pressed, center)
                            val isTransformGesture =
                                pressed.size >= 2 || zoomState.scale > 1.01f || consumedTransformGesture
                            gestureTracker.update(zoomState, pressed.size, center, span)
                            if (isTransformGesture) {
                                consumedTransformGesture = true
                                pressed.forEach { it.consume() }
                            }
                        }
                    }
                }
                .pointerInput(url, zoomState) {
                    detectTapGestures(onDoubleTap = { tapOffset -> zoomState.toggleDoubleTap(tapOffset) })
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = "插图预览",
                contentScale = ContentScale.Fit,
                onSuccess = { result ->
                    val size = result.painter.intrinsicSize
                    zoomState.updateImageSize(Size(size.width, size.height))
                },
                modifier = Modifier.fillMaxSize().graphicsLayer(
                    scaleX = zoomState.scale,
                    scaleY = zoomState.scale,
                    transformOrigin = zoomState.transformOrigin,
                    translationX = zoomState.offset.x,
                    translationY = zoomState.offset.y,
                ),
            )
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Text("关闭", color = Color.White)
            }
        }
    }
}
