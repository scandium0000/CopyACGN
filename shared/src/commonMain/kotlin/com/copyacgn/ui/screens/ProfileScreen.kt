// Modified by CopyACGN V1-A (2026-12-09): add the Android local-video entry.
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.copyacgn.ui.state.AppUiState
import com.copyacgn.ui.reader.displaySourceText

/** A compact profile hub. Each group links to one focused management route. */
@Composable
fun ProfileScreen(
    state: AppUiState,
    onOpenDataSources: () -> Unit,
    onOpenNetworkToolbox: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenLocalVideos: (() -> Unit)? = null,
    onOpenDownloads: (() -> Unit)? = null,
    onOpenWork: (com.copyacgn.domain.model.WorkSummary) -> Unit = {},
) {
    var recentExpanded by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(
                            Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("本地用户", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("游客模式 · 无需登录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ProfileStat(
                            value = state.library.size.toString(),
                            label = "收藏作品",
                            modifier = Modifier.weight(1f),
                        )
                        ProfileStat(
                            value = state.progress.size.toString(),
                            label = "已有进度",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        "当前数据源：${displaySourceText(state.providerDisplayName)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "统计仅反映当前应用状态；收藏与进度目前保存在此设备上，尚未接入跨设备同步。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { recentExpanded = !recentExpanded }
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("最近浏览", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        Text("${state.browseHistory.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = if (recentExpanded) "⌄" else "›",
                            modifier = Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (recentExpanded) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        if (state.browseHistory.isEmpty()) {
                            Text("浏览过的作品会自动保存在这里。", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            state.browseHistory.take(20).forEach { entry ->
                                ProfileActionRow(
                                    title = entry.summary.title,
                                    subtitle = when (entry.summary.type) { com.copyacgn.domain.model.ContentType.MANGA -> "漫画"; com.copyacgn.domain.model.ContentType.LIGHT_NOVEL -> "轻小说"; com.copyacgn.domain.model.ContentType.ANIME -> "动漫" },
                                    icon = { Text("◷", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) },
                                    onClick = { onOpenWork(entry.summary) },
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            ProfileGroup(title = "数据源与连接") {
                ProfileActionRow(
                    title = "数据源管理",
                    subtitle = "应用 Provider、漫画镜像与动漫目录源",
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    onClick = onOpenDataSources,
                )
                ProfileActionRow(
                    title = "网络工具箱",
                    subtitle = "API 端点、连接测试与网络策略",
                    icon = { Text("⌁", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) },
                    onClick = onOpenNetworkToolbox,
                )
            }
        }

        if (onOpenDownloads != null) {
            item {
                ProfileGroup(title = "下载与离线") {
                    ProfileActionRow(
                        title = "下载管理",
                        subtitle = "查看后台任务、进度与本地文件；导出或删除离线内容",
                        icon = { Text("↓", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) },
                        onClick = onOpenDownloads,
                    )
                }
            }
        }

        if (onOpenLocalVideos != null) {
            item {
                ProfileGroup(title = "本地媒体") {
                    ProfileActionRow(
                        title = "本地视频",
                        subtitle = "从设备选择文件，保存播放位置并继续观看",
                        icon = { Text("▶", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) },
                        onClick = onOpenLocalVideos,
                    )
                }
            }
        }

        item {
            ProfileGroup(title = "外观与偏好") {
                ProfileActionRow(
                    title = "外观与语言",
                    subtitle = "主题模式与全局繁简显示",
                    icon = { Text("◐", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) },
                    onClick = onOpenAppearance,
                )
            }
        }

        item {
            ProfileGroup(title = "其他") {
                ProfileActionRow(
                    title = "关于 CopyACGN",
                    subtitle = "项目说明、当前能力与开源信息",
                    icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                    onClick = onOpenAbout,
                )
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
    }
}

@Composable
private fun ProfileStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ProfileGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun ProfileActionRow(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            icon()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(modifier = Modifier.padding(start = 54.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    }
}
