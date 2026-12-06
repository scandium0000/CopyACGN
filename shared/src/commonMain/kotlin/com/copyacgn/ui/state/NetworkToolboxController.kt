package com.copyacgn.ui.state

import com.copyacgn.data.network.HostProbe
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.network.HostProbeResult
import com.copyacgn.domain.network.ProviderNetworkProfile
import com.copyacgn.domain.network.NetworkPlatformCapabilities
import com.copyacgn.domain.network.ProxyPolicy
import com.copyacgn.domain.network.DnsPolicy
import com.copyacgn.domain.network.ProviderNetworkProfileValidator
import com.copyacgn.domain.repository.ProviderNetworkSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NetworkToolboxUiState(
    val profiles: List<ProviderNetworkProfile> = emptyList(),
    val selectedProviderId: ProviderId? = null,
    val profile: ProviderNetworkProfile? = null,
    val apiBaseUrlDraft: String = "",
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val results: List<HostProbeResult> = emptyList(),
    val loadErrorMessage: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val platformCapabilities: NetworkPlatformCapabilities = NetworkPlatformCapabilities(
        label = "Shared KMP default transport",
        supportedProxyPolicies = setOf(ProxyPolicy.SYSTEM),
        supportedDnsPolicies = setOf(DnsPolicy.SYSTEM),
        supportsCustomCaImport = false,
        supportsHtmlFallback = false,
    ),
)

/** Provider-scoped settings editor and explicitly user-triggered diagnostics. */
class NetworkToolboxController(
    private val scope: CoroutineScope,
    private val repository: ProviderNetworkSettingsRepository,
    private val probe: HostProbe,
    private val platformCapabilities: NetworkPlatformCapabilities = NetworkPlatformCapabilities(
        label = "Shared KMP default transport",
        supportedProxyPolicies = setOf(ProxyPolicy.SYSTEM),
        supportedDnsPolicies = setOf(DnsPolicy.SYSTEM),
        supportsCustomCaImport = false,
        supportsHtmlFallback = false,
    ),
) {
    private val _state = MutableStateFlow(NetworkToolboxUiState(platformCapabilities = platformCapabilities))
    val state: StateFlow<NetworkToolboxUiState> = _state.asStateFlow()
    private var loadJob: Job? = null
    private var operationJob: Job? = null
    private var loadGeneration = 0L
    private var operationGeneration = 0L

    fun load() {
        val generation = ++loadGeneration
        loadJob?.cancel()
        loadJob = scope.launch {
            _state.update { it.copy(isLoading = true, loadErrorMessage = null, errorMessage = null) }
            try {
                val profiles = repository.getAll()
                if (generation != loadGeneration) return@launch
                val selected = _state.value.selectedProviderId
                    ?.let { id -> profiles.firstOrNull { it.providerId == id } }
                    ?: profiles.firstOrNull()
                _state.update { current ->
                    current.copy(
                        profiles = profiles,
                        selectedProviderId = selected?.providerId,
                        profile = selected,
                        apiBaseUrlDraft = selected?.apiBaseUrl.orEmpty(),
                        isLoading = false,
                        loadErrorMessage = null,
                        errorMessage = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (generation == loadGeneration) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            loadErrorMessage = failure.message ?: "无法读取网络配置。",
                        )
                    }
                }
            }
        }
    }

    fun selectProvider(providerId: ProviderId) {
        val profile = _state.value.profiles.firstOrNull { it.providerId == providerId } ?: return
        cancelOperation()
        _state.update {
            it.copy(
                selectedProviderId = providerId,
                profile = profile,
                apiBaseUrlDraft = profile.apiBaseUrl,
                results = emptyList(),
                loadErrorMessage = null,
                errorMessage = null,
                infoMessage = null,
                isSaving = false,
                isTesting = false,
            )
        }
    }

    fun updateApiBaseUrl(value: String) {
        _state.update { it.copy(apiBaseUrlDraft = value, errorMessage = null, infoMessage = null) }
    }

    fun selectProxyPolicy(policy: ProxyPolicy) {
        val current = _state.value.profile ?: return
        if (policy !in platformCapabilities.supportedProxyPolicies) return
        _state.update { it.copy(profile = current.copy(proxyPolicy = policy), infoMessage = null, errorMessage = null) }
    }

    fun selectDnsPolicy(policy: DnsPolicy) {
        val current = _state.value.profile ?: return
        if (policy !in platformCapabilities.supportedDnsPolicies) return
        _state.update { it.copy(profile = current.copy(dnsPolicy = policy), infoMessage = null, errorMessage = null) }
    }

    fun save() {
        val profile = draftProfile() ?: return
        cancelOperation()
        val generation = operationGeneration
        operationJob = scope.launch {
            _state.update {
                it.copy(isSaving = true, isTesting = false, errorMessage = null, infoMessage = null)
            }
            try {
                val validated = ProviderNetworkProfileValidator.validate(profile)
                repository.save(validated)
                val profiles = repository.getAll()
                if (generation != operationGeneration) return@launch
                _state.update {
                    it.copy(
                        profiles = profiles,
                        profile = validated,
                        apiBaseUrlDraft = validated.apiBaseUrl,
                        loadErrorMessage = null,
                        isSaving = false,
                        infoMessage = "已保存。后续请求会读取该 Provider 的新端点。",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (generation == operationGeneration) {
                    _state.update { it.copy(isSaving = false, errorMessage = failure.message ?: "网络配置校验失败。") }
                }
            }
        }
    }

    fun test() {
        val profile = draftProfile() ?: return
        cancelOperation()
        val generation = operationGeneration
        operationJob = scope.launch {
            _state.update {
                it.copy(isTesting = true, isSaving = false, results = emptyList(), errorMessage = null, infoMessage = null)
            }
            try {
                val validated = ProviderNetworkProfileValidator.validate(profile)
                val results = probe.probe(validated)
                if (generation == operationGeneration) {
                    _state.update { it.copy(isTesting = false, results = results) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (generation == operationGeneration) {
                    _state.update { it.copy(isTesting = false, errorMessage = failure.message ?: "连接诊断失败。") }
                }
            }
        }
    }

    /** Cancel route-owned work and synchronously clear all transient busy flags. */
    fun close() {
        loadGeneration++
        loadJob?.cancel()
        loadJob = null
        cancelOperation()
        _state.update {
            it.copy(isLoading = false, isSaving = false, isTesting = false)
        }
    }

    private fun cancelOperation() {
        operationGeneration++
        operationJob?.cancel()
        operationJob = null
    }

    private fun draftProfile(): ProviderNetworkProfile? {
        val current = _state.value.profile ?: return null
        val url = _state.value.apiBaseUrlDraft.trim()
        return current.copy(
            apiBaseUrl = url,
            endpoints = current.endpoints.mapIndexed { index, endpoint ->
                if (index == 0) endpoint.copy(baseUrl = url) else endpoint
            },
        )
    }
}
