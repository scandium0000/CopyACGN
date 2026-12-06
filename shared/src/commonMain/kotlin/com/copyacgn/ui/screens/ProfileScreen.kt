package com.copyacgn.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.network.HostHealthState
import com.copyacgn.domain.network.ProxyPolicy
import com.copyacgn.domain.network.DnsPolicy
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.ui.components.displayName
import com.copyacgn.ui.state.AppUiState
import com.copyacgn.ui.state.NetworkToolboxController
import com.copyacgn.ui.state.NetworkToolboxUiState

@Composable
fun ProfileScreen(
    state: AppUiState,
    onSelectTheme: (Boolean?) -> Unit,
    onSelectProvider: (ProviderId) -> Unit,
    networkState: NetworkToolboxUiState,
    networkController: NetworkToolboxController,
) {
    LaunchedEffect(networkController) { networkController.load() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text("外观", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(state.darkThemeOverride == null, { onSelectTheme(null) }, label = { Text("跟随系统") })
                FilterChip(state.darkThemeOverride == false, { onSelectTheme(false) }, label = { Text("浅色") })
                FilterChip(state.darkThemeOverride == true, { onSelectTheme(true) }, label = { Text("深色") })
            }
        }
        item {
            InfoCard("数据源") {
                state.availableProviders.forEach { provider ->
                    FilterChip(
                        provider.id == state.currentProviderId,
                        { onSelectProvider(provider.id) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(provider.displayName) },
                    )
                }
                when (state.currentProviderId.value) {
                    "builtin" -> Text(
                        "开发组合源用于验证漫画／轻小说与动漫元数据分支。它不提供播放解析或第三方账户接入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    "bangumi" -> Text(
                        "Bangumi 使用公开 v0 元数据 API；默认排除 NSFW 搜索结果，不实现收藏写入或视频播放。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        "离线 Fixtures 用于验证 UI、模型与数据流程，不访问网络。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
            NetworkToolboxCard(
                state = networkState,
                controller = networkController,
            )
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
                Text("C1 已覆盖目录、搜索、作品详情、动态标签筛选、Provider 网络配置与 Bangumi 公开元数据。")
                Text(
                    "正文阅读、可靠下载、播放、AniList、规则引擎和持久化属于后续阶段；没有接入的能力不会显示为可用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NetworkToolboxCard(
    state: NetworkToolboxUiState,
    controller: NetworkToolboxController,
) {
    InfoCard("网络与数据源") {
        if (state.profiles.isEmpty()) {
            Text("当前没有可配置 Provider 的网络档案。")
        } else {
            Text("网络配置按 Provider 隔离。当前首个接入档案为 Bangumi 公开 API；其他 Provider 的网络通道仍使用各自内置端点。", style = MaterialTheme.typography.bodySmall)
            state.profiles.forEach { profile ->
                FilterChip(
                    selected = state.selectedProviderId == profile.providerId,
                    onClick = { controller.selectProvider(profile.providerId) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(profile.displayName) },
                )
            }
            state.profile?.let { profile ->
                Text("代理策略", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = profile.proxyPolicy == ProxyPolicy.SYSTEM,
                        onClick = { controller.selectProxyPolicy(ProxyPolicy.SYSTEM) },
                        enabled = ProxyPolicy.SYSTEM in state.platformCapabilities.supportedProxyPolicies,
                        label = { Text("系统") },
                    )
                    FilterChip(
                        selected = profile.proxyPolicy == ProxyPolicy.NONE,
                        onClick = { controller.selectProxyPolicy(ProxyPolicy.NONE) },
                        enabled = ProxyPolicy.NONE in state.platformCapabilities.supportedProxyPolicies,
                        label = { Text("直连") },
                    )
                    FilterChip(
                        selected = profile.proxyPolicy == ProxyPolicy.HTTP,
                        onClick = { controller.selectProxyPolicy(ProxyPolicy.HTTP) },
                        enabled = ProxyPolicy.HTTP in state.platformCapabilities.supportedProxyPolicies,
                        label = { Text("HTTP") },
                    )
                    FilterChip(
                        selected = profile.proxyPolicy == ProxyPolicy.SOCKS5,
                        onClick = { controller.selectProxyPolicy(ProxyPolicy.SOCKS5) },
                        enabled = ProxyPolicy.SOCKS5 in state.platformCapabilities.supportedProxyPolicies,
                        label = { Text("SOCKS5") },
                    )
                }
                Text("DNS 策略", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = profile.dnsPolicy == DnsPolicy.SYSTEM,
                        onClick = { controller.selectDnsPolicy(DnsPolicy.SYSTEM) },
                        enabled = DnsPolicy.SYSTEM in state.platformCapabilities.supportedDnsPolicies,
                        label = { Text("系统 DNS") },
                    )
                    FilterChip(
                        selected = profile.dnsPolicy == DnsPolicy.DOH,
                        onClick = { controller.selectDnsPolicy(DnsPolicy.DOH) },
                        enabled = DnsPolicy.DOH in state.platformCapabilities.supportedDnsPolicies,
                        label = { Text("DoH") },
                    )
                    FilterChip(
                        selected = profile.dnsPolicy == DnsPolicy.IPV4_PREFERRED,
                        onClick = { controller.selectDnsPolicy(DnsPolicy.IPV4_PREFERRED) },
                        enabled = DnsPolicy.IPV4_PREFERRED in state.platformCapabilities.supportedDnsPolicies,
                        label = { Text("IPv4 优先") },
                    )
                }
                Text(
                    "${state.platformCapabilities.label}：仅启用已声明支持的策略。TLS 与主机名校验始终开启。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                Button(onClick = controller::save, enabled = !state.isSaving && !state.isTesting) {
                    Text(if (state.isSaving) "保存中…" else "保存")
                }
                Button(onClick = controller::test, enabled = !state.isSaving && !state.isTesting) {
                    Text(if (state.isTesting) "诊断中…" else "测试节点")
                }
            }
            if (state.isTesting || state.isSaving) CircularProgressIndicator()
            state.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
            Text("当前传输沿用平台默认 TLS、系统代理与系统 DNS。应用内 HTTP/SOCKS5 代理切换、DoH、自定义 CA、区域线路和 WebView fallback 尚未接入；未声明支持的选项保持禁用。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

private fun ProviderCapability.displayName() = when (this) {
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
