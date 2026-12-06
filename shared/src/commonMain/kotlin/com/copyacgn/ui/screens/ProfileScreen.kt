package com.copyacgn.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppUiState

/**
 * Personal center based on Copycopy's information hierarchy, adapted to CopyACGN's
 * current local-first capabilities. Unimplemented tools are deliberately not exposed
 * as active actions.
 */
@Composable
fun ProfileScreen(
    state: AppUiState,
    onSelectTheme: (Boolean?) -> Unit,
    onSelectProvider: (ProviderId) -> Unit,
    onOpenNetworkToolbox: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val pinnedCount = state.library.count { it.pinned }
    val progressCount = state.progress.size

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            ProfileIdentityCard(
                shelfCount = state.library.size,
                progressCount = progressCount,
                onClick = onOpenLibrary,
            )
        }

        item {
            SectionHeading("我的内容")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileStatCard(
                    modifier = Modifier.weight(1f),
                    value = state.library.size.toString(),
                    label = "书架作品",
                    onClick = onOpenLibrary,
                )
                ProfileStatCard(
                    modifier = Modifier.weight(1f),
                    value = pinnedCount.toString(),
                    label = "已置顶",
                    onClick = onOpenLibrary,
                )
                ProfileStatCard(
                    modifier = Modifier.weight(1f),
                    value = progressCount.toString(),
                    label = "进度记录",
                    onClick = onOpenLibrary,
                )
            }
        }

        item {
            InfoCard("数据源管理") {
                Text(
                    "选择当前使用的内容 Provider。当前版本仍采用统一 Provider 选择；漫画／轻小说与动漫独立选择、镜像分组和自定义来源将在 Provider Manager 重构中接入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.availableProviders.forEach { provider ->
                    FilterChip(
                        selected = provider.id == state.currentProviderId,
                        onClick = { onSelectProvider(provider.id) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(provider.displayName) },
                    )
                }
                Text(
                    "当前来源：${state.providerDisplayName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "内容类型：${state.providerSupportedTypes.joinToString(" / ") { it.displayName() }}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "已声明能力：${state.providerCapabilities.joinToString(" · ") { it.displayName() }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    providerDescription(state.currentProviderId.value),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ProviderCapability.PLAYBACK !in state.providerCapabilities) {
                    Text(
                        "当前来源不提供视频播放能力；作品元数据、分集结构与媒体播放仍由不同适配器负责。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SectionHeading("工具与管理")
            Spacer(Modifier.height(8.dp))
            ProfileActionRow(
                icon = Icons.Rounded.Refresh,
                title = "网络工具箱",
                description = "查看已配置 Provider 的网络端点与连接诊断",
                onClick = onOpenNetworkToolbox,
            )
            Spacer(Modifier.height(8.dp))
            ProfileActionRow(
                icon = Icons.Rounded.Favorite,
                title = "书架与阅读进度",
                description = "查看收藏作品、置顶项目及已记录的阅读／观看进度",
                onClick = onOpenLibrary,
            )
        }

        item {
            InfoCard("外观与主题") {
                Text(
                    "选择应用的颜色主题。跟随系统会使用设备当前的明暗模式。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            InfoCard("关于 CopyACGN") {
                Text(
                    "CopyACGN",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "漫画 · 轻小说 · 动漫",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "项目采用本地优先设计。书架、阅读进度和网络配置的持久化仍在开发中；当前内存数据在应用进程结束后不会保证保留。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "CopyACGN 项目代码采用 Apache-2.0 许可；第三方组件、来源与内容保留各自的许可及权利声明。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ProfileIdentityCard(
    shelfCount: Int,
    progressCount: Int,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                modifier = Modifier.size(54.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    "CopyACGN 本地用户",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "本地模式 · 无需注册",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "${shelfCount} 部书架作品 · ${progressCount} 条进度记录",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProfileStatCard(
    modifier: Modifier,
    value: String,
    label: String,
    onClick: () -> Unit,
) {
    Card(modifier = modifier.clickable(onClick = onClick)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProfileActionRow(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

private fun providerDescription(providerId: String): String = when (providerId) {
    "builtin" -> "内置组合源当前连接 CopyManga 漫画／轻小说目录与樱花动漫公开网页目录。它不提供视频媒体地址解析。"
    "bangumi" -> "Bangumi 适配器提供公开动漫元数据；不提供视频播放，也不执行账户收藏写入。"
    "mock" -> "离线 Fixtures 仅用于验证 UI、模型与数据流程，不访问网络。"
    else -> "该 Provider 的详细用途以其适配器声明和已启用能力为准。"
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
