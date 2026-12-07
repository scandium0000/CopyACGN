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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppUiState

/** Profile is a local settings hub; network diagnostics live on their own route. */
@Composable
fun ProfileScreen(
    state: AppUiState,
    onSelectTheme: (Boolean?) -> Unit,
    onSelectProvider: (ProviderId) -> Unit,
    onOpenNetworkToolbox: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("个人中心", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "管理数据源、外观与应用运行环境。",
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
                        "builtin" -> "内置组合源用于验证漫画／轻小说与动漫元数据分支，不提供播放解析或第三方账户接入。"
                        "bangumi" -> "Bangumi 使用公开元数据 API；默认排除 NSFW 搜索结果，不实现收藏写入或视频播放。"
                        else -> "离线 Fixtures 用于验证 UI、模型与数据流程，不访问网络。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard("切换数据源") {
                state.availableProviders.forEach { provider ->
                    FilterChip(
                        selected = provider.id == state.currentProviderId,
                        onClick = { onSelectProvider(provider.id) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(provider.displayName) },
                    )
                }
            }
        }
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
                    "查看 Provider 端点、连接状态与平台支持的网络策略。网络配置使用独立页面，避免与个人设置混在一起。",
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
                Text("书架、阅读进度和网络配置目前使用内存仓库。")
                Text(
                    "应用重启后这些数据不会保留；持久化存储尚未接入。网络配置当前不存放 Token、Cookie 或密码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard("当前版本能力") {
                Text("目录、搜索、作品详情、动态标签筛选、Provider 网络配置与公开元数据。")
                Text(
                    "正文阅读、可靠下载、播放和持久化属于后续阶段；没有接入的能力不会显示为可用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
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
