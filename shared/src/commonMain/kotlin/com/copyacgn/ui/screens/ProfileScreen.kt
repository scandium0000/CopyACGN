package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppUiState

@Composable
fun ProfileScreen(state: AppUiState, onSelectTheme: (Boolean?) -> Unit, onSelectProvider: (ProviderId) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text("外观", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(state.darkThemeOverride == null, { onSelectTheme(null) }, label = { Text("跟随系统") })
                FilterChip(state.darkThemeOverride == false, { onSelectTheme(false) }, label = { Text("浅色") })
                FilterChip(state.darkThemeOverride == true, { onSelectTheme(true) }, label = { Text("深色") })
            }
        }
        item { InfoCard("数据源") {
            state.availableProviders.forEach { provider ->
                FilterChip(provider.id == state.currentProviderId, { onSelectProvider(provider.id) }, modifier = Modifier.fillMaxWidth(), label = { Text(provider.displayName) })
            }
            if (state.currentProviderId.value == "builtin") Text(
                "开发版默认组合 CopyManga 漫画／轻小说与樱花动漫公开 HTML 目录。动漫仅展示元数据和剧集线路结构，不抓取播放地址；可随时切换离线 Fixtures。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            ) else if (state.currentProviderId.value != "mock") Text(
                "实验适配器仅使用公开元数据，不包含登录、支付或阅读正文。节点可用性以实际请求为准。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.currentProviderId.value != "mock") Text(
                "开发默认启用不代表生产发布已通过内容权利、站点条款或隐私审查；公开可访问不等于已获内容授权。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } }
        item { InfoCard("当前数据源") {
            Text(state.providerDisplayName)
            Text(
                "内容分支：${state.providerSupportedTypes.joinToString(" / ") { it.displayName() }}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(state.providerCapabilities.joinToString(" · ") { it.displayName() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ContentType.ANIME !in state.providerSupportedTypes) Text(
                "动漫是独立分支，但当前数据源不提供动漫目录或播放。离线 Fixtures 可用于验证动漫详情与剧集结构。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } }
        item { InfoCard("存储状态") {
            Text("书架和阅读进度目前保存在内存中。")
            Text("重启应用后不会保留；SQLDelight 持久化尚未接入。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        item { InfoCard("开发范围") {
            Text("C1 已接入云端目录、搜索、详情与章节／剧集结构，并保留离线 Fixtures。")
            Text("正文阅读、简繁转换和可靠下载将分别进入 C2、C3、C4；当前不会显示伪造的可用入口。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
}
@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); content()
    } }
}
private fun ProviderCapability.displayName() = when (this) {
    ProviderCapability.CATALOG -> "目录"; ProviderCapability.SEARCH -> "搜索"; ProviderCapability.WORK_DETAIL -> "详情"
    ProviderCapability.CONTENT_STRUCTURE -> "章节"; ProviderCapability.MANGA_PAGES -> "漫画页面"
    ProviderCapability.NOVEL_CONTENT -> "小说正文"; ProviderCapability.PLAYBACK -> "播放"
}
