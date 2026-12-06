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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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

/** Profile is a lightweight destination; network diagnostics live on their own route. */
@Composable
fun ProfileScreen(
    state: AppUiState,
    onSelectTheme: (Boolean?) -> Unit,
    onSelectProvider: (ProviderId) -> Unit,
    onOpenNetworkToolbox: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            InfoCard("外观") {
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
            InfoCard("数据源") {
                state.availableProviders.forEach { provider ->
                    FilterChip(
                        selected = provider.id == state.currentProviderId,
                        onClick = { onSelectProvider(provider.id) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(provider.displayName) },
                    )
                }
                val description = when (state.currentProviderId.value) {
                    "builtin" -> "开发组合源用于验证漫画／轻小说与动漫元数据分支。它不提供播放解析或第三方账户接入。"
                    "bangumi" -> "Bangumi 使用公开 v0 元数据 API；默认排除 NSFW 搜索结果，不实现收藏写入或视频播放。"
                    else -> "离线 Fixtures 用于验证 UI、模型与数据流程，不访问网络。"
                }
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard("当前数据源能力") {
                Text(state.providerDisplayName)
                Text(
                    "内容分支：${state.providerSupportedTypes.joinToString(" / ") { it.displayName() }}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    state.providerCapabilities.joinToString(" · ") { it.displayName() },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ProviderCapability.PLAYBACK !in state.providerCapabilities) {
                    Text(
                        "此数据源没有播放能力。元数据、剧集结构与媒体播放是独立能力。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            InfoCard("网络工具箱") {
                Text(
                    "Provider 端点配置与节点诊断使用独立页面，避免在个人中心首次组合时加载整套网络配置表单。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onOpenNetworkToolbox, modifier = Modifier.fillMaxWidth()) {
                    Text("打开网络工具箱")
                }
            }
        }
        item {
            InfoCard("存储状态") {
                Text("书架、阅读进度和网络配置目前使用内存仓库。")
                Text(
                    "重启应用后不会保留；SQLDelight 持久化与安全凭证存储尚未接入。网络配置当前不存放 Token、Cookie 或密码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard("开发范围") {
                Text("当前版本提供目录、搜索、作品详情、动态标签筛选、Provider 网络配置与 Bangumi 公开元数据。")
                Text(
                    "正文阅读、可靠下载、播放、AniList、规则引擎和持久化属于后续阶段；没有接入的能力不会显示为可用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
