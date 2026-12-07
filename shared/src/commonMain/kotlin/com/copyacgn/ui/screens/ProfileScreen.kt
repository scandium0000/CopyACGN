package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.data.provider.anime.AnimeSourceCandidate
import com.copyacgn.data.provider.anime.AnimeSourceOption
import com.copyacgn.data.provider.anime.AnimeSourceSettingsStore
import com.copyacgn.data.provider.anime.AnimeSourceCatalog
import com.copyacgn.data.provider.copymanga.CopyMangaMirrorCatalog
import com.copyacgn.data.provider.copymanga.CopyMangaMirrorOption
import com.copyacgn.data.provider.copymanga.CopyMangaMirrorSettingsStore
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppUiState

/** Profile is a local settings hub; detailed network diagnostics live on their own route. */
@Composable
fun ProfileScreen(
    state: AppUiState,
    onSelectTheme: (Boolean?) -> Unit,
    onSelectProvider: (ProviderId) -> Unit,
    onOpenNetworkToolbox: () -> Unit,
    mirrorSettings: CopyMangaMirrorSettingsStore,
    animeSourceSettings: AnimeSourceSettingsStore,
    animeSourceOptions: List<AnimeSourceOption>,
    onRefreshContent: () -> Unit,
) {
    val mirrorSelection by mirrorSettings.state.collectAsState()
    val animeSelection by animeSourceSettings.state.collectAsState()
    val isBuiltInAggregate = state.currentProviderId.value == "builtin"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("个人中心", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "分别管理漫画／轻小说镜像与动漫目录源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard("当前数据源") {
                Text(state.providerDisplayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "内容分支：${state.providerSupportedTypes.joinToString(" / ") { it.displayName() }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.providerCapabilities.sortedBy { it.name }) { capability ->
                        FilterChip(
                            selected = true,
                            onClick = {},
                            enabled = false,
                            label = { Text(capability.displayName()) },
                        )
                    }
                }
                Text(
                    when (state.currentProviderId.value) {
                        "builtin" -> "内置组合源中，漫画与轻小说共用 CopyManga；动漫使用独立目录适配器。两个设置互不覆盖。"
                        "bangumi" -> "Bangumi 使用公开动漫元数据 API；不提供视频播放，也不写入用户收藏。"
                        else -> "离线 Fixtures 用于验证 UI、模型与数据流程，不访问网络。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard("切换应用级 Provider") {
                state.availableProviders.forEach { provider ->
                    FilterChip(
                        selected = provider.id == state.currentProviderId,
                        onClick = { onSelectProvider(provider.id) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(provider.displayName) },
                    )
                }
                Text(
                    "应用级 Provider 与下面的内容源选择是两层设置。下方镜像／目录源选择只作用于内置组合源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            CopyMangaMirrorCard(
                selectedMapiId = mirrorSelection.mapiMirrorId,
                selectedApiId = mirrorSelection.apiMirrorId,
                enabled = isBuiltInAggregate,
                onSelectMapi = { id ->
                    mirrorSettings.selectMangaMirror(id)
                    if (isBuiltInAggregate) onRefreshContent()
                },
                onSelectApi = { id ->
                    mirrorSettings.selectApiMirror(id)
                    if (isBuiltInAggregate) onRefreshContent()
                },
            )
        }
        item {
            AnimeSourceSelectorCard(
                selectedId = animeSelection.sourceId,
                sources = animeSourceOptions,
                enabled = isBuiltInAggregate,
                onSelect = { id ->
                    animeSourceSettings.selectSource(id)
                    if (isBuiltInAggregate) onRefreshContent()
                },
            )
        }
        item { AnimeSourceInventoryCard(AnimeSourceCatalog.candidates) }
        item {
            InfoCard("外观设置") {
                Text("主题模式", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    FilterChip(
                        selected = state.darkThemeOverride == null,
                        onClick = { onSelectTheme(null) },
                        label = { Text("跟随系统") },
                    )
                    FilterChip(
                        selected = state.darkThemeOverride == false,
                        onClick = { onSelectTheme(false) },
                        label = { Text("浅色") },
                    )
                    FilterChip(
                        selected = state.darkThemeOverride == true,
                        onClick = { onSelectTheme(true) },
                        label = { Text("深色") },
                    )
                }
            }
        }
        item {
            InfoCard("网络工具箱") {
                Text(
                    "在独立页面查看已配置 Provider 的连接状态与网络策略。CopyManga 的 MAPI/API 首选节点在本页分别管理。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onOpenNetworkToolbox, modifier = Modifier.fillMaxWidth()) {
                    Text("打开网络工具箱")
                }
            }
        }
        item {
            InfoCard("数据与隐私") {
                Text("镜像优先级和动漫目录源选择目前保存在应用内存状态中。")
                Text(
                    "应用进程结束后这些选择会恢复默认值；持久化存储尚未接入。当前网络配置不保存 Token、Cookie 或密码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard("当前版本能力") {
                Text("目录、搜索、作品详情、动态标签筛选、双通道镜像首选项和独立动漫元数据源选择。")
                Text(
                    "动漫源是各自独立的目录／元数据 Provider，不是 CopyManga 的 URL 镜像。未完成专属适配和来源审查的候选站点不会被设为可用源；本版本不实现视频播放。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
    }
}

@Composable
private fun CopyMangaMirrorCard(
    selectedMapiId: String,
    selectedApiId: String,
    enabled: Boolean,
    onSelectMapi: (String) -> Unit,
    onSelectApi: (String) -> Unit,
) {
    InfoCard("漫画 + 轻小说镜像站") {
        Text(
            "漫画与轻小说共用 CopyManga 源体系，但 MAPI 与 API 是两组独立节点。选中的节点会成为首选；节点不可用时才尝试同组备用节点。每个通道的一次网络调用最多自动尝试 3 个节点；单个端点跨 MAPI/API 回退时最多尝试 6 个节点。详情和多页目录等组合操作可能包含多次这样的有界调用。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("MAPI 镜像（漫画目录、详情与章节）", style = MaterialTheme.typography.labelLarge)
        Text(
            "当前首选：${CopyMangaMirrorCatalog.mapiMirrors.firstOrNull { it.id == selectedMapiId }?.baseUrl.orEmpty()}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        MirrorOptionsRow(
            options = CopyMangaMirrorCatalog.mapiMirrors,
            selectedId = selectedMapiId,
            enabled = enabled,
            onSelect = onSelectMapi,
        )
        Text("API 镜像（轻小说请求与漫画回退）", style = MaterialTheme.typography.labelLarge)
        Text(
            "当前首选：${CopyMangaMirrorCatalog.apiMirrors.firstOrNull { it.id == selectedApiId }?.baseUrl.orEmpty()}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        MirrorOptionsRow(
            options = CopyMangaMirrorCatalog.apiMirrors,
            selectedId = selectedApiId,
            enabled = enabled,
            onSelect = onSelectApi,
        )
        Text(
            if (enabled) "选择会立即影响内置组合源发出的请求；配置目前只保存在内存中。"
            else "切换到“内置组合源”后才能修改这组设置。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MirrorOptionsRow(
    options: List<CopyMangaMirrorOption>,
    selectedId: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun AnimeSourceSelectorCard(
    selectedId: String,
    sources: List<AnimeSourceOption>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    InfoCard("动漫目录源（独立选择）") {
        Text(
            "动漫站点不是同一套 API 的镜像。这里只能选择已经注册专属适配器的元数据源；选项会实际切换目录、搜索和详情请求，不会切换视频播放地址。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(sources, key = { it.id }) { source ->
                FilterChip(
                    selected = source.id == selectedId,
                    onClick = { onSelect(source.id) },
                    enabled = enabled,
                    label = { Text(source.displayName) },
                )
            }
        }
        sources.firstOrNull { it.id == selectedId }?.let { source ->
            Text("当前动漫源：${source.displayName} · ${source.endpointLabel}", style = MaterialTheme.typography.labelLarge)
            Text(source.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            if (enabled) "切换后会刷新内置组合源目录；已打开作品的详情仍按作品 ID 路由回原 Provider。"
            else "此选择只作用于内置组合源。当前使用其他应用级 Provider，设置暂不可编辑。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AnimeSourceInventoryCard(candidates: List<AnimeSourceCandidate>) {
    InfoCard("动漫候选站点（非活动镜像）") {
        Text(
            "这些是此前整理的独立站点候选清单，不会被当作樱花动漫的镜像节点。每个站点启用前都需要独立确认域名、服务条款、页面结构、分页规则和适龄内容过滤。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        candidates.forEach { candidate ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(candidate.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(candidate.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                Text(
                    candidate.domains.joinToString(" / "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(candidate.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            "参考项目 ${AnimeSourceCatalog.REFERENCE_PROJECT} 是站点资料索引，不是可请求的动漫源。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

private fun ProviderCapability.displayName(): String = when (this) {
    ProviderCapability.CATALOG -> "目录"
    ProviderCapability.SEARCH -> "搜索"
    ProviderCapability.WORK_DETAIL -> "详情"
    ProviderCapability.CONTENT_STRUCTURE -> "章节／剧集结构"
    ProviderCapability.MANGA_PAGES -> "漫画页面"
    ProviderCapability.NOVEL_CONTENT -> "小说正文"
    ProviderCapability.PLAYBACK -> "播放"
    ProviderCapability.FILTER_OPTIONS -> "动态筛选"
    ProviderCapability.NETWORK_SETTINGS -> "网络配置"
}
