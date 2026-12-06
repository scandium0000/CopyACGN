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
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.ui.state.AppUiState

@Composable
fun ProfileScreen(
    state: AppUiState,
    onSelectTheme: (Boolean?) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                text = "外观",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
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
        item {
            InfoCard(title = "当前数据源") {
                Text("CopyACGN Offline Fixtures")
                Text(
                    text = state.providerCapabilities.joinToString(" · ") { it.displayName() },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard(title = "存储状态") {
                Text("书架和阅读进度目前保存在内存中。")
                Text(
                    text = "重启应用后不会保留；SQLDelight 持久化尚未接入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            InfoCard(title = "开发范围") {
                Text("A3 页面与交互已接入 A2 Repository。")
                Text(
                    text = "本地小说导入、正文解析与阅读器属于后续 A4，不会在目录页伪造可用入口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InfoCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

private fun ProviderCapability.displayName(): String = when (this) {
    ProviderCapability.CATALOG -> "目录"
    ProviderCapability.SEARCH -> "搜索"
    ProviderCapability.WORK_DETAIL -> "详情"
    ProviderCapability.CONTENT_STRUCTURE -> "章节"
    ProviderCapability.MANGA_PAGES -> "漫画页面"
    ProviderCapability.NOVEL_CONTENT -> "小说正文"
    ProviderCapability.PLAYBACK -> "播放"
}
