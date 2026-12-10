// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.model.SeasonId
import com.copyacgn.ui.reader.displaySourceText

/** V1-B.2 resolves only source-declared direct media URLs; V1-B.3 attaches Media3. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimePlaybackScreen(
    contentId: String,
    episodeId: String,
    lineId: String,
    workTitle: String,
    episodeTitle: String,
    lineTitle: String,
    providerPath: String? = null,
    playbackSource: PlaybackSource?,
    canPlay: Boolean,
    onPlay: () -> Unit,
    isResolving: Boolean,
    resolutionError: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val request = remember(contentId, episodeId, lineId) {
        PlaybackRequest(
            contentId = ContentId(contentId),
            episodeId = EpisodeId(episodeId),
            lineId = SeasonId(lineId),
            providerPath = providerPath,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        displaySourceText(workTitle),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    displaySourceText(episodeTitle),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    displaySourceText(lineTitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        isResolving -> {
                            Text("正在解析播放资源", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "正在读取该分集页面明确声明的媒体地址。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        resolutionError != null -> {
                            Text("暂时无法解析播放源", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                resolutionError,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = onRetry) { Text("重试解析") }
                        }
                        playbackSource != null -> {
                            Text("已找到公开媒体资源", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "线路：${displaySourceText(playbackSource.displayName)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "格式：${playbackSource.protocol.displayName()}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "播放清单来自公开线路；实际媒体分段由 HLS 播放器按清单读取。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = onPlay, enabled = canPlay) { Text(if (canPlay) "开始播放" else "当前平台暂不支持联网播放") }
                        }
                        else -> {
                            Text("等待播放解析", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("请求标识：${request.episodeId.value}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private fun PlaybackProtocol.displayName(): String = when (this) {
    PlaybackProtocol.HLS -> "HLS"
    PlaybackProtocol.DASH -> "DASH"
    PlaybackProtocol.PROGRESSIVE -> "渐进式媒体"
    PlaybackProtocol.UNKNOWN -> "未知"
}
