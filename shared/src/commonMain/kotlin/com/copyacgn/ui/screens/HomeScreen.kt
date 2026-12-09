package com.copyacgn.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.ui.components.ContentTypeFilter
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.components.WorkCover
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.reader.displaySourceText
import com.copyacgn.ui.state.AppUiState
import com.copyacgn.ui.state.HomeController
import com.copyacgn.ui.state.HomeShelfUiState
import com.copyacgn.ui.state.HomeUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    appState: AppUiState,
    homeState: HomeUiState,
    controller: HomeController,
    onSelectType: (ContentType?) -> Unit,
    onOpenWork: (WorkSummary) -> Unit,
    onOpenMore: (ContentType) -> Unit,
) {
    LaunchedEffect(appState.currentProviderId, appState.providerSupportedTypes) {
        controller.beginSession()
    }

    val supportedTypes = appState.providerSupportedTypes
    val homeStateMatchesProvider = homeState.providerId == appState.currentProviderId
    val visibleTypes = appState.selectedType?.let(::listOf)
        ?: supportedTypes.sortedBy { it.ordinal }

    PullToRefreshBox(
        isRefreshing = homeState.isRefreshing,
        onRefresh = controller::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 0.dp, end = 0.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
        item(key = "home_header") {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "发现好作品",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "不必先想好要找什么，随便逛逛也许会有新发现。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ContentTypeFilter(
                    selectedType = appState.selectedType,
                    onSelect = onSelectType,
                    supportedTypes = supportedTypes,
                )
            }
        }

        if (!homeStateMatchesProvider) {
            item(key = "home_provider_switch_loading") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator()
                    Text("正在切换数据源…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (supportedTypes.isEmpty()) {
            item(key = "home_initial_loading") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator()
                    Text("正在准备内容货架…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (visibleTypes.isEmpty()) {
            item(key = "home_unsupported_type") {
                HomeMessageCard(
                    title = "当前数据源未接入${appState.selectedType?.displayName().orEmpty()}目录",
                    message = "切换到其他内容类型，或在数据源管理中选择支持该类型的 Provider。",
                )
            }
        } else {
            visibleTypes.forEach { type ->
                item(key = "home_shelf_${type.name}") {
                    HomeShelf(
                        type = type,
                        shelf = homeState.shelves[type] ?: HomeShelfUiState(),
                        onOpenWork = onOpenWork,
                        onOpenMore = { onOpenMore(type) },
                        onRetry = { controller.retry(type) },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun HomeShelf(
    type: ContentType,
    shelf: HomeShelfUiState,
    onOpenWork: (WorkSummary) -> Unit,
    onOpenMore: () -> Unit,
    onRetry: () -> Unit,
) {
    val works = shelf.items
    val featured = works.take(FEATURED_COUNT)
    val continued = works.drop(FEATURED_COUNT).take(CONTINUE_COUNT)
    val moreWorks = works.drop(FEATURED_COUNT + CONTINUE_COUNT)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(type.displayName(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    when (type) {
                        ContentType.MANGA -> "漫画作品与连载更新"
                        ContentType.LIGHT_NOVEL -> "轻小说与文字故事"
                        ContentType.ANIME -> "动画作品与剧集目录"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onOpenMore, enabled = works.isNotEmpty()) {
                Text("更多作品 ›")
            }
        }

        when {
            shelf.isLoading && works.isEmpty() -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                }
            }
            shelf.errorMessage != null && works.isEmpty() -> {
                HomeMessageCard(
                    title = "${type.displayName()}暂时无法加载",
                    message = shelf.errorMessage,
                    actionLabel = "重试",
                    onAction = onRetry,
                )
            }
            works.isEmpty() -> {
                HomeMessageCard(
                    title = "暂无${type.displayName()}作品",
                    message = "当前数据源没有返回可展示的作品。",
                )
            }
            else -> {
                if (featured.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShelfSubheading("精选浏览", "展示当前目录首批作品，方便快速发现内容")
                        FeaturedCarousel(works = featured, onOpenWork = onOpenWork)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShelfSubheading(
                        title = "继续浏览",
                        description = if (continued.isNotEmpty()) "接着看看这类作品里的其他选择" else "当前首批目录还没有更多作品",
                    )
                    if (continued.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(continued, key = { it.id.value }) { work ->
                                WorkCard(
                                    work = work,
                                    onClick = { onOpenWork(work) },
                                    modifier = Modifier.width(132.dp),
                                )
                            }
                        }
                    } else {
                        Text(
                            "可以先从精选作品开始；更多目录会在下方的完整列表中查看。",
                            modifier = Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShelfSubheading(
                        title = "更多作品",
                        description = "已加载 ${works.size} 部${type.displayName()}作品",
                    )
                    if (moreWorks.isNotEmpty()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            moreWorks.chunked(3).forEach { rowWorks ->
                                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    rowWorks.forEach { work ->
                                        WorkCard(
                                            work = work,
                                            onClick = { onOpenWork(work) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(3 - rowWorks.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            "首批目录中的作品已在上方展示。点击标题旁的“更多作品”打开独立列表。",
                            modifier = Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (shelf.errorMessage != null && works.isNotEmpty()) {
            HomeMessageCard(
                title = "后续目录加载失败",
                message = shelf.errorMessage,
                actionLabel = "重试",
                onAction = onRetry,
            )
        }
    }
}

@Composable
private fun ShelfSubheading(title: String, description: String) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FeaturedCarousel(
    works: List<WorkSummary>,
    onOpenWork: (WorkSummary) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { works.size })
    LaunchedEffect(works.map { it.id }) { pagerState.scrollToPage(0) }

    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 10.dp,
        ) { page ->
            val work = works[page]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.62f)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onOpenWork(work) },
            ) {
                WorkCover(
                    work = work,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    showFallbackText = false,
                )
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.38f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.86f),
                        ),
                    ),
                )
                Column(
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        work.type.displayName(),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFB8D2FF),
                    )
                    Text(
                        displaySourceText(work.title),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        displaySourceText(work.authors.joinToString(" / ").ifBlank { "查看作品详情" }),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (works.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(works.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(5.dp)
                            .width(if (selected) 20.dp else 5.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeMessageCard(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

private const val FEATURED_COUNT = 4
private const val CONTINUE_COUNT = 6
