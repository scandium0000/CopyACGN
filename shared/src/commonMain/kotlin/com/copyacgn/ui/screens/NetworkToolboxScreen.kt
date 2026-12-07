package com.copyacgn.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.network.DnsPolicy
import com.copyacgn.domain.network.HostHealthState
import com.copyacgn.domain.network.ProviderNetworkProfile
import com.copyacgn.domain.network.ProxyPolicy
import com.copyacgn.ui.state.NetworkToolboxController
import com.copyacgn.ui.state.NetworkToolboxUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkToolboxScreen(
    state: NetworkToolboxUiState,
    controller: NetworkToolboxController,
    onBack: () -> Unit,
) {
    LaunchedEffect(controller) { controller.load() }
    DisposableEffect(controller) {
        onDispose { controller.close() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("网络工具箱", fontWeight = FontWeight.SemiBold) },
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
                Text("连接与端点", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "按 Provider 管理公开 API 的连接参数，并检查当前平台实际支持的网络策略。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.isLoading) {
                InfoCard("正在读取配置") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text("正在读取 Provider 网络档案…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            state.loadErrorMessage?.let { message ->
                InfoCard("配置读取失败") {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    Button(onClick = controller::load, enabled = !state.isLoading) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null)
                        Text("重新加载配置")
                    }
                }
            }

            if (state.profiles.isEmpty() && !state.isLoading && state.loadErrorMessage == null) {
                InfoCard("没有可配置的数据源") {
                    Text("当前没有 Provider 声明可配置的网络档案。")
                }
            } else if (state.profiles.isNotEmpty()) {
                InfoCard("数据源") {
                    Text(
                        "每个 Provider 的网络配置相互隔离。选择数据源后，下面只会编辑该 Provider 声明的端点。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.profiles.forEach { profile ->
                            FilterChip(
                                selected = state.selectedProviderId == profile.providerId,
                                onClick = { controller.selectProvider(profile.providerId) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(profile.displayName) },
                            )
                        }
                    }
                }

                state.profile?.let { profile ->
                    InfoCard("API 端点") {
                        Text(
                            "只接受当前 Provider 白名单内的 HTTPS 地址，不支持的 Host 不会被保存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = state.apiBaseUrlDraft,
                            onValueChange = controller::updateApiBaseUrl,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("API Base URL") },
                            supportingText = { Text("例如：https://api.example.com") },
                            singleLine = true,
                        )
                        Text(
                            "当前配置：${profile.endpoints.count { it.enabled }} / ${profile.endpoints.size} 个端点已启用",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    InfoCard("代理与 DNS") {
                        PolicyChoices(profile, state, controller)
                    }

                    InfoCard("保存与诊断") {
                        Text(
                            "先保存配置，再运行节点测试。测试结果会显示连通性、HTTP 状态和耗时，不会自动切换未验证的端点。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = controller::save,
                                enabled = !state.isSaving && !state.isTesting,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (state.isSaving) "保存中…" else "保存配置")
                            }
                            Button(
                                onClick = controller::test,
                                enabled = !state.isSaving && !state.isTesting,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (state.isTesting) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                                }
                                Text(if (state.isTesting) "诊断中…" else "测试节点")
                            }
                        }
                        if (state.isTesting || state.isSaving) {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                        }
                        state.infoMessage?.let { message ->
                            Text(message, color = MaterialTheme.colorScheme.primary)
                        }
                        state.errorMessage?.let { message ->
                            Text(message, color = MaterialTheme.colorScheme.error)
                        }
                    }

                    if (state.results.isNotEmpty()) {
                        InfoCard("节点诊断结果") {
                            state.results.forEach { result ->
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            result.endpoint,
                                            modifier = Modifier.weight(1f),
                                            fontWeight = FontWeight.Medium,
                                        )
                                        if (result.state == HostHealthState.API_HEALTHY ||
                                            result.state == HostHealthState.NETWORK_REACHABLE
                                        ) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = "连接可用",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    Text(
                                        buildString {
                                            append(result.state.displayName())
                                            result.httpStatus?.let { append(" · HTTP $it") }
                                            result.elapsedMs?.let { append(" · ${it}ms") }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (result.state == HostHealthState.UNREACHABLE ||
                                            result.state == HostHealthState.DNS_FAILURE ||
                                            result.state == HostHealthState.CONNECTION_TIMEOUT ||
                                            result.state == HostHealthState.TLS_FAILURE ||
                                            result.state == HostHealthState.HTTP_ERROR
                                        ) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    result.detail?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            InfoCard("平台安全边界") {
                Text(
                    "只启用当前平台明确声明支持的网络策略。TLS 与主机名校验始终开启；未接入的 DoH、代理类型、自定义 CA 或媒体解析能力不会通过界面伪装成可用功能。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PolicyChoices(
    profile: ProviderNetworkProfile,
    state: NetworkToolboxUiState,
    controller: NetworkToolboxController,
) {
    Text("代理策略", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(
            ProxyPolicy.SYSTEM to "系统",
            ProxyPolicy.NONE to "直连",
            ProxyPolicy.HTTP to "HTTP",
            ProxyPolicy.SOCKS5 to "SOCKS5",
        ).forEach { (policy, label) ->
            FilterChip(
                selected = profile.proxyPolicy == policy,
                onClick = { controller.selectProxyPolicy(policy) },
                enabled = policy in state.platformCapabilities.supportedProxyPolicies,
                label = { Text(label) },
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("DNS 策略", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(
            DnsPolicy.SYSTEM to "系统 DNS",
            DnsPolicy.DOH to "DoH",
            DnsPolicy.IPV4_PREFERRED to "IPv4 优先",
        ).forEach { (policy, label) ->
            FilterChip(
                selected = profile.dnsPolicy == policy,
                onClick = { controller.selectDnsPolicy(policy) },
                enabled = policy in state.platformCapabilities.supportedDnsPolicies,
                label = { Text(label) },
            )
        }
    }
    Text(
        "${state.platformCapabilities.label}：仅启用已声明支持的策略。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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

private fun HostHealthState.displayName(): String = when (this) {
    HostHealthState.NETWORK_REACHABLE -> "网络可达"
    HostHealthState.API_HEALTHY -> "API 正常"
    HostHealthState.AUTH_REQUIRED -> "需要认证"
    HostHealthState.RATE_LIMITED -> "触发限流"
    HostHealthState.BLOCKED_OR_FORBIDDEN -> "访问被拒绝"
    HostHealthState.INVALID_RESPONSE -> "响应结构异常"
    HostHealthState.DNS_FAILURE -> "DNS 解析失败"
    HostHealthState.CONNECTION_TIMEOUT -> "连接超时"
    HostHealthState.TLS_FAILURE -> "TLS／证书失败"
    HostHealthState.HTTP_ERROR -> "HTTP 错误"
    HostHealthState.UNREACHABLE -> "连接失败"
}
