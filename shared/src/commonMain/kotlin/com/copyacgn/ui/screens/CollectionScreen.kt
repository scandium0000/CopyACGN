package com.copyacgn.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.copyacgn.ui.components.*
import com.copyacgn.ui.state.AppTab
import com.copyacgn.ui.state.AppUiState

private enum class CatalogSort(val label: String) {
    TITLE_ASC("标题正序"),
    TITLE_DESC("标题倒序"),
    TYPE("类型分组"),
}

@Composable
fun CollectionContent(
    state: AppUiState,
    onOpenWork: (WorkSummary) -> Unit,
    onSelectType: (ContentType?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var rankSort by rememberSaveable(state.currentProviderId.value, state.selectedType) {
        mutableStateOf(CatalogSort.TITLE_ASC)
    }
    val visibleWorks = state.visibleCatalog
    val works = if (state.selectedTab == AppTab.RANK) {
        when (rankSort) {
            CatalogSort.TITLE_ASC -> visibleWorks.sortedBy { it.title.lowercase() }
            CatalogSort.TITLE_DESC -> visibleWorks.sortedByDescending { it.title.lowercase() }
            CatalogSort.TYPE -> visibleWorks.sortedWith(compareBy({ it.type.ordinal }, { it.title.lowercase() }))
        }
    } else visibleWorks
    if (works.isEmpty() && !state.isCatalogLoading) {
        Column(modifier.fillMaxSize()) {
            CollectionHeader(state, onSelectType)
            val type = state.selectedType
            EmptyState(
                title = if (!state.supportsSelectedType && type != null) {
                    "当前数据源未接入${type.displayName()}目录"
                } else {
                    "当前分类没有作品"
                },
                subtitle = if (type == ContentType.ANIME) {
                    "动漫是独立内容分支。可切换数据源查看动漫目录与剧集结构；播放能力需要单独审查和接入。"
                } else {
                    "切换内容类型，或稍后重试。"
                },
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            CollectionHeader(state, onSelectType)
        }
        when (state.selectedTab) {
            AppTab.HOME -> homeContent(works, onOpenWork)
            AppTab.RANK -> rankingContent(works, rankSort, { rankSort = it }, onOpenWork)
            else -> items(works, key = { it.id.value }) { work ->
                WorkCard(
                    work = work,
                    onClick = { onOpenWork(work) },
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
    }
}

private fun LazyGridScope.homeContent(
    works: List<WorkSummary>,
    onOpenWork: (WorkSummary) -> Unit,
) {
    val featured = works.take(5)
    val recommendations = works.take(10)
    item(span = { GridItemSpan(maxLineSpan) }) {
        FeaturedWorks(featured, onOpenWork)
    }
    item(span = { GridItemSpan(maxLineSpan) }) {
        SectionHeader(
            title = "继续浏览",
            subtitle = "横向滑动查看当前目录；作品顺序不代表实时热度。",
        )
    }
    item(span = { GridItemSpan(maxLineSpan) }) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(recommendations.size, key = { recommendations[it].id.value }) { index ->
                val work = recommendations[index]
                WorkCard(
                    work = work,
                    onClick = { onOpenWork(work) },
                    modifier = Modifier.width(156.dp),
                )
            }
        }
    }
    val remaining = works.drop(10)
    if (remaining.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader("更多作品", "当前数据源已加载 ${works.size} 部作品。")
        }
        items(remaining, key = { it.id.value }) { work ->
            WorkCard(
                work = work,
                onClick = { onOpenWork(work) },
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

private fun LazyGridScope.rankingContent(
    works: List<WorkSummary>,
    sort: CatalogSort,
    onSortChange: (CatalogSort) -> Unit,
    onOpenWork: (WorkSummary) -> Unit,
) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(CatalogSort.entries.size) { index ->
                val option = CatalogSort.entries[index]
                FilterChip(
                    selected = sort == option,
                    onClick = { onSortChange(option) },
                    label = { Text(option.label) },
                )
            }
        }
    }
    rankedItems(works, onOpenWork)
}

private fun LazyGridScope.rankedItems(
    works: List<WorkSummary>,
    onOpenWork: (WorkSummary) -> Unit,
) {
    items(works.size, key = { works[it].id.value }) { index ->
        val work = works[index]
        WorkCard(
            work = work,
            onClick = { onOpenWork(work) },
            badge = "#${index + 1}",
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@Composable
private fun CollectionHeader(state: AppUiState, onSelectType: (ContentType?) -> Unit) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            when (state.selectedTab) {
                AppTab.HOME -> {
                    Text("发现好作品", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${state.providerDisplayName} · 漫画、轻小说与动漫分支",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AppTab.CATEGORY -> {
                    Text("按内容类型浏览", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "漫画、轻小说和动漫共享导航，但分别使用章节、分卷和剧集结构。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AppTab.RANK -> {
                    Text("目录排序", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "序号仅表示本地排序结果 · 并非实时云端榜单",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> Unit
            }
        }
        Spacer(Modifier.height(16.dp))
        ContentTypeFilter(
            selectedType = state.selectedType,
            onSelect = onSelectType,
            supportedTypes = state.providerSupportedTypes,
        )
    }
}

@Composable
private fun FeaturedWorks(works: List<WorkSummary>, onOpenWork: (WorkSummary) -> Unit) {
    val pagerState = rememberPagerState(pageCount = { works.size })
    LaunchedEffect(works.map { it.id }) {
        if (pagerState.currentPage >= works.size) pagerState.scrollToPage(0)
    }
    Column {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 40.dp),
            pageSpacing = 12.dp,
        ) { page ->
            val work = works[page]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.55f)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { onOpenWork(work) },
            ) {
                WorkCover(
                    work = work,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    showFallbackText = false,
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.45f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.92f),
                        ),
                    ),
                )
                Column(
                    modifier = Modifier.align(Alignment.BottomStart).padding(20.dp),
                ) {
                    Text(
                        text = work.type.displayName(),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFACC7FF),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = work.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = work.authors.joinToString(" / ").ifBlank { "查看作品详情" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.86f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (works.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(works.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .height(6.dp)
                            .width(if (selected) 22.dp else 6.dp)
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
