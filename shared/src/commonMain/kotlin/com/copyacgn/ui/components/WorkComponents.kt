package com.copyacgn.ui.components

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyRowItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.ui.reader.displaySourceText
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.domain.provider.FilterGroup

fun ContentType.displayName(): String = when (this) {
    ContentType.MANGA -> "漫画"
    ContentType.LIGHT_NOVEL -> "轻小说"
    ContentType.ANIME -> "动漫"
}

@Composable
fun ContentTypeFilter(
    selectedType: ContentType?,
    onSelect: (ContentType?) -> Unit,
    modifier: Modifier = Modifier,
    supportedTypes: Set<ContentType> = ContentType.entries.toSet(),
    includeAll: Boolean = true,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (includeAll) {
            item {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { onSelect(null) },
                    label = { Text("全部") },
                )
            }
        }
        lazyRowItems(ContentType.entries) { type ->
            FilterChip(
                selected = selectedType == type,
                onClick = { onSelect(type) },
                enabled = type in supportedTypes,
                label = { Text(type.displayName()) },
                trailingIcon = if (type !in supportedTypes) {
                    { Text("未接入", style = MaterialTheme.typography.labelSmall) }
                } else null,
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentTypeSegmentedBar(
    selectedType: ContentType?,
    onSelect: (ContentType?) -> Unit,
    modifier: Modifier = Modifier,
    supportedTypes: Set<ContentType> = ContentType.entries.toSet(),
    includeAll: Boolean = false,
) {
    val options: List<Pair<ContentType?, String>> = buildList {
        if (includeAll) add(null to "全部")
        ContentType.entries.forEach { type -> add(type to type.displayName()) }
    }
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (type, label) ->
            SegmentedButton(
                selected = selectedType == type,
                onClick = { onSelect(type) },
                enabled = type == null || type in supportedTypes,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                label = { Text(label, maxLines = 1, softWrap = false) },
            )
        }
    }
}

/** A compact, source-driven filter panel shared by catalog browsing and search. */
@Composable
fun ProviderFilterPanel(
    groups: List<FilterGroup>,
    selectedFilters: Map<FilterDimension, Set<String>>,
    onToggle: (FilterDimension, String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    hasUnappliedChanges: Boolean,
    onApply: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (groups.isEmpty()) return

    val selectedCount = selectedFilters.values.sumOf { it.size }
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("筛选条件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            hasUnappliedChanges -> "筛选已更改，尚未应用"
                            selectedCount > 0 -> "已选择 $selectedCount 项"
                            else -> "按数据源提供的标签缩小范围"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasUnappliedChanges) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hasUnappliedChanges) {
                    TextButton(onClick = onApply) { Text("应用") }
                }
                if (selectedCount > 0) {
                    TextButton(onClick = onClear) { Text("清空") }
                }
                TextButton(onClick = { onExpandedChange(!expanded) }) {
                    Text(if (expanded) "收起" else "展开")
                }
            }

            if (expanded) {
                Spacer(Modifier.height(6.dp))
                groups.forEach { group ->
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text(
                            displaySourceText(group.label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.height(5.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            lazyRowItems(group.options) { option ->
                                FilterChip(
                                    selected = option.value in selectedFilters[group.dimension].orEmpty(),
                                    onClick = { onToggle(group.dimension, option.value) },
                                    label = {
                                        Text(displaySourceText(option.label) + (option.count?.let { " ($it)" } ?: ""))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WorkGrid(
    works: List<WorkSummary>,
    onOpenWork: (WorkSummary) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable (() -> Unit)? = null,
    minCardWidth: Dp = 112.dp,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minCardWidth),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (header != null) {
            item(span = { GridItemSpan(maxLineSpan) }) { header() }
        }
        gridItems(works, key = { it.id.value }) { work ->
            WorkCard(work = work, onClick = { onOpenWork(work) })
        }
    }
}

/** Copycopy-inspired compact cover card; data shown is limited to WorkSummary fields. */
@Composable
fun WorkCard(
    work: WorkSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.73f)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
            ) {
                WorkCover(
                    work = work,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    showFallbackText = false,
                )
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
                    shape = RoundedCornerShape(5.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(
                        text = badge ?: work.type.displayName(),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                work.score?.let { score ->
                    Surface(
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(score.toString(), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
                Text(
                    text = displaySourceText(work.title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val supporting = displaySourceText(work.authors.joinToString(" / ").ifBlank {
                    work.platform ?: work.releaseDate ?: work.type.displayName()
                })
                Spacer(Modifier.height(2.dp))
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun WorkCover(
    work: WorkSummary,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    showFallbackText: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val container = when (work.type) {
        ContentType.MANGA -> colors.primaryContainer
        ContentType.LIGHT_NOVEL -> colors.tertiaryContainer
        ContentType.ANIME -> colors.secondaryContainer
    }
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        if (work.coverUrl != null) {
            SubcomposeAsyncImage(
                model = work.coverUrl,
                contentDescription = "${displaySourceText(work.title)}封面",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { CoverFallback(work, showFallbackText = false) },
                error = { CoverFallback(work, showFallbackText = showFallbackText) },
            )
        } else {
            CoverFallback(work, showFallbackText = showFallbackText)
        }
    }
}

@Composable
private fun CoverFallback(work: WorkSummary, showFallbackText: Boolean) {
    Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            modifier = Modifier.align(Alignment.Center).size(28.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
        )
        if (showFallbackText) {
            Column(modifier = Modifier.align(Alignment.BottomStart)) {
                Text(
                    text = work.type.displayName(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = displaySourceText(work.title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
fun EmptyState(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun ErrorBanner(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.width(12.dp))
            OutlinedButton(onClick = onRetry) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("重试")
            }
        }
    }
}
