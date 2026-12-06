package com.copyacgn.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
                title = { Text("网络工具箱") },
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NetworkToolboxCard(state, controller)
        }
    }
}

@Composable
private fun NetworkToolboxCard(
    state: NetworkToolboxUiState,
    controller: NetworkToolboxController,
) {
    InfoCard("网络与数据源") {
        if (state.isLoading) {
            CircularProgressIndicator()
            Text("正在读取网络配置…", style = MaterialTheme.typography.bodySmall)
        }
        state.loadErrorMessage?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
            Button(onClick = controller::load, enabled = !state.isLoading) {
                Text(if (state.isLoading) "正在重试…" else "重新加载配置")
            }
        }
        state.errorMessage?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
        }
        if (state.profiles.isEmpty() && !state.isLoading && state.loadErrorMessage == null) {
            Text("当前没有可配置 Provider 的网络档案。")
        } else if (state.profiles.isNotEmpty()) {
            Text(
                "网络配置按 Provider 隔离。当前首个接入档案为 Bangumi 公开 API；其他 Provider 的网络通道仍使用各自内置端点。",
                style = MaterialTheme.typography.bodySmall,
            )
            state.profiles.forEach { profile ->
                FilterChip(
                    selected = state.selectedProviderId == profile.providerId,
                    onClick = { controller.selectProvider(profile.providerId) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(profile.displayName) },
                )
            }
            state.profile?.let { profile ->
                PolicyChoices(profile, state, controller)
            }
            OutlinedTextField(
                value = state.apiBaseUrlDraft,
                onValueChange = controller::updateApiBaseUrl,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("API Base URL") },
                supportingText = { Text("仅允许当前 Provider 白名单内的 HTTPS Host。") },
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = controller::save,
                    enabled = !state.isSaving && !state.isTesting,
                ) { Text(if (state.isSaving) "保存中…" else "保存") }
                Button(
                    onClick = controller::test,
                    enabled = !state.isSaving && !state.isTesting,
                ) { Text(if (state.isTesting) "诊断中…" else "测试节点") }
            }
            if (state.isTesting || state.isSaving) CircularProgressIndicator()
            state.infoMessage?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            state.results.forEach { result ->
                Text(
                    "${result.endpoint} · ${result.state.displayName()}" +
                        (result.httpStatus?.let { " · HTTP $it" } ?: "") +
                        (result.elapsedMs?.let { " · ${it}ms" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                result.detail?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "当前传输沿用平台默认 TLS、系统代理与系统 DNS。应用内 HTTP/SOCKS5 代理切换、DoH、自定义 CA、区域线路和 WebView fallback 尚未接入；未声明支持的选项保持禁用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PolicyChoices(
    profile: ProviderNetworkProfile,
    state: NetworkToolboxUiState,
    controller: NetworkToolboxController,
) {
    Text("代理策略", style = MaterialTheme.typography.labelLarge)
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
    Text("DNS 策略", style = MaterialTheme.typography.labelLarge)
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
        "${state.platformCapabilities.label}：仅启用已声明支持的策略。TLS 与主机名校验始终开启。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
