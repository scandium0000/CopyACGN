package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.data.provider.anime.AnimeSourceCandidate
import com.copyacgn.data.provider.anime.AnimeSourceCatalog
import com.copyacgn.data.provider.anime.AnimeSourceOption
import com.copyacgn.data.provider.anime.AnimeSourceSettingsStore
import com.copyacgn.data.provider.copymanga.CopyMangaMirrorCatalog
import com.copyacgn.data.provider.copymanga.CopyMangaMirrorOption
import com.copyacgn.data.provider.copymanga.CopyMangaMirrorSettingsStore
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.ui.state.AppUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataSourceManagementScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onSelectProvider: (ProviderId) -> Unit,
    mirrorSettings: CopyMangaMirrorSettingsStore,
    animeSourceSettings: AnimeSourceSettingsStore,
    animeSourceOptions: List<AnimeSourceOption>,
    onRefreshContent: () -> Unit,
) {
    val mirrorSelection by mirrorSettings.state.collectAsState()
    val animeSelection by animeSourceSettings.state.collectAsState()
    val isBuiltInAggregate = state.currentProviderId.value == "builtin"
    var showCandidates by rememberSaveable { mutableStateOf(false) }
    val visibleProviders = state.availableProviders.filter {
        it.id.value != "mock" || it.id == state.currentProviderId
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("数据源管理", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("应用级数据源", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "选择应用当前使用的 Provider。综合源内部的漫画镜像与动漫目录源在下方分别管理。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "注意：镜像与动漫目录源选择目前仅保存在本次运行中；重启应用后会恢复默认值。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            SourceCard("当前 Provider") {
                Text(state.providerDisplayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    visibleProviders.forEach { provider ->
                        FilterChip(
                            selected = provider.id == state.currentProviderId,
                            onClick = { onSelectProvider(provider.id) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(provider.displayName) },
                        )
                    }
                }
                if (state.currentProviderId.value == "mock") {
                    Text(
                        "当前使用的是开发测试数据源，仅用于验证界面和数据流程。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }

            SourceCard("漫画与轻小说") {
                Text("两类内容共用 CopyManga 源体系，MAPI 和 API 分别保留首选节点与备用节点。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("MAPI 镜像", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                Text(
                    "首选：${CopyMangaMirrorCatalog.mapiMirrors.firstOrNull { it.id == mirrorSelection.mapiMirrorId }?.baseUrl.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                MirrorOptionsRow(
                    options = CopyMangaMirrorCatalog.mapiMirrors,
                    selectedId = mirrorSelection.mapiMirrorId,
                    enabled = isBuiltInAggregate,
                    onSelect = { id ->
                        mirrorSettings.selectMangaMirror(id)
                        if (isBuiltInAggregate) onRefreshContent()
                    },
                )
                Text("API 镜像", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                Text(
                    "首选：${CopyMangaMirrorCatalog.apiMirrors.firstOrNull { it.id == mirrorSelection.apiMirrorId }?.baseUrl.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                MirrorOptionsRow(
                    options = CopyMangaMirrorCatalog.apiMirrors,
                    selectedId = mirrorSelection.apiMirrorId,
                    enabled = isBuiltInAggregate,
                    onSelect = { id ->
                        mirrorSettings.selectApiMirror(id)
                        if (isBuiltInAggregate) onRefreshContent()
                    },
                )
                Text(
                    if (isBuiltInAggregate) "修改后立即影响内置综合源的后续请求。"
                    else "切换到内置综合源后，才能编辑这组镜像设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SourceCard("动漫目录源") {
                Text(
                    "动漫站点是独立 Provider，不是同一 API 的镜像。这里只展示已经注册适配器的目录／元数据源，不代表视频播放源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(animeSourceOptions, key = { it.id }) { source ->
                        FilterChip(
                            selected = source.id == animeSelection.sourceId,
                            onClick = {
                                animeSourceSettings.selectSource(source.id)
                                if (isBuiltInAggregate) onRefreshContent()
                            },
                            enabled = isBuiltInAggregate,
                            label = { Text(source.displayName) },
                        )
                    }
                }
                animeSourceOptions.firstOrNull { it.id == animeSelection.sourceId }?.let { source ->
                    Text("${source.displayName} · ${source.endpointLabel}", style = MaterialTheme.typography.labelLarge)
                    Text(source.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    if (isBuiltInAggregate) "切换后刷新动漫目录；已打开作品的详情仍由原作品 ID 路由。"
                    else "动漫分支设置只作用于内置综合源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SourceCard("尚未接入的候选来源") {
                Text(
                    "候选站点不会被当成可用镜像。每个站点都必须单独完成适配、分页验证和来源政策审查。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { showCandidates = !showCandidates }) {
                    Text(if (showCandidates) "收起候选来源" else "查看 ${AnimeSourceCatalog.candidates.size} 个候选来源")
                }
                if (showCandidates) AnimeCandidateList(AnimeSourceCatalog.candidates)
                Text(
                    "参考项目 ${AnimeSourceCatalog.REFERENCE_PROJECT} 是资料索引，不是可请求的动漫源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MirrorOptionsRow(
    options: List<CopyMangaMirrorOption>,
    selectedId: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        items(options, key = { it.id }) { option ->
            FilterChip(
                selected = option.id == selectedId,
                onClick = { onSelect(option.id) },
                enabled = enabled,
                label = { Text(option.label) },
            )
        }
    }
}

@Composable
private fun AnimeCandidateList(candidates: List<AnimeSourceCandidate>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        candidates.forEach { candidate ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(candidate.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(candidate.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                Text(candidate.domains.joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Text(candidate.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SourceCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
