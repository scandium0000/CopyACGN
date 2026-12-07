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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as lazyRowItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.copyacgn.ui.components.EmptyState
import com.copyacgn.ui.components.SectionHeader
import com.copyacgn.ui.components.WorkCard
import com.copyacgn.ui.components.WorkCover
import com.copyacgn.ui.components.displayName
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
            EmptyState(
                title = if (!state.supportsSelectedType && state.selectedType != null) {
                    "当前数据源未接入${state.selectedType.displayName()}目录"
                } else {
                    "当前目录暂时没有作品"
                },
                subtitle = if (state.selectedType == ContentType.ANIME) {
                    "动漫是独立内容分支。可切换数据源查看动漫目录与剧集结构；播放能力需要单独接入和验证。"
                } else {
                    "切换内容类型，或稍后刷新目录。"
                },
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(148.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            CollectionHeader(state, onSelectType)
        }
        when (state.selectedTab) {
            AppTab.HOME -> homeContent(works, onOpenWork)
            AppTab.RANK -> rankingContent(works, rankSort, { rankSort = it }, onOpenWork)
            else -> gridItems(works, key = { it.id.value }) { work ->
                WorkCard(work = work, onClick = { onOpenWork(work) })
            }
        }
    }
}

private fun LazyGridScope.homeContent(
    works: List<WorkSummary>,
    onOpenWork: (WorkSummary) -> Unit,
) {
    val featured = works.take(5)
    val quickBrowse = works.drop(featured.size).take(10)
    item(span = { GridItemSpan(maxLineSpan) }) {
        FeaturedWorks(featured, onOpenWork)
    }
    if (quickBrowse.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(
                title = "继续浏览",
                subtitle = "从当前数据源目录中继续发现作品。",
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                lazyRowItems(quickBrowse, key = { it.id.value }) { work ->
                    WorkCard(
                        work = work,
                        onClick = { onOpenWork(work) },
                        modifier = Modifier.width(148.dp),
                    )
                }
            }
        }
    }
    val remaining = works.drop(featured.size + quickBrowse.size)
    if (remaining.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(
                title = "更多作品",
                subtitle = "当前目录已加载 ${works.size} 部作品。",
            )
        }
        gridItems(remaining, key = { it.id.value }) { work ->
            WorkCard(work = work, onClick = { onOpenWork(work) })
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
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(
                title = "目录排行视图",
                subtitle = "当前数据源未提供统一实时榜单；这里按本地规则排列已加载作品。",
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                lazyRowItems(CatalogSort.entries.size) { index ->
                    val option = CatalogSort.entries[index]
                    FilterChip(
                        selected = sort == option,
                        onClick = { onSortChange(option) },
                        label = { Text(option.label) },
                    )
                }
            }
        }
    }
    gridItems(works.size, key = { works[it].id.value }) { index ->
        val work = works[index]
        WorkCard(
            work = work,
            onClick = { onOpenWork(work) },
            badge = "#${index + 1}",
        )
    }
}

@Composable
private fun CollectionHeader(state: AppUiState, onSelectType: (ContentType?) -> Unit) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            when (state.selectedTab) {
                AppTab.HOME -> {
                    Text("发现好作品", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${state.providerDisplayName} · 漫画、轻小说与动漫目录",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AppTab.CATEGORY -> {
                    Text("按内容类型浏览", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "不同内容类型使用各自的数据源筛选与目录结构。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AppTab.RANK -> {
                    Text("排行与发现", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "序号是当前已加载目录的本地排序结果，并非实时云端榜单。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> Unit
            }
        }
        Spacer(Modifier.height(10.dp))
        ContentTypeFilter(
            selectedType = state.selectedType,
            onSelect = onSelectType,
            supportedTypes = state.providerSupportedTypes,
        )
    }
}

@Composable
private fun FeaturedWorks(works: List<WorkSummary>, onOpenWork: (WorkSummary) -> Unit) {
    if (works.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { works.size })
    LaunchedEffect(works.map { it.id }) {
        // A new Provider/type result set should always start at its first featured work.
        pagerState.scrollToPage(0)
    }
    Column {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 36.dp),
            pageSpacing = 10.dp,
        ) { page ->
            val work = works[page]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.55f)
                    .clip(RoundedCornerShape(20.dp))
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
                            0.42f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.9f),
                        ),
                    ),
                )
                Column(
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = work.type.displayName(),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFB8D2FF),
                    )
                    Text(
                        text = work.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = work.authors.joinToString(" / ").ifBlank { "查看作品详情" },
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
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(works.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        Modifier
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
