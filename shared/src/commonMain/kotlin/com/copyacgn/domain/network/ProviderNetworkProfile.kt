package com.copyacgn.domain.network

import com.copyacgn.domain.model.ProviderId
import io.ktor.http.Url

/** Policy values describe app-level configuration; unsupported platform controls remain disabled. */
enum class ProxyPolicy { NONE, SYSTEM, HTTP, SOCKS5 }
enum class DnsPolicy { SYSTEM, DOH, IPV4_PREFERRED }
enum class FallbackPolicy { DISABLED, PUBLIC_HTML_ONLY }

data class EndpointProfile(
    val id: String,
    val baseUrl: String,
    val priority: Int = 0,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank()) { "Endpoint ID must not be blank." }
        require(priority >= 0) { "Endpoint priority must not be negative." }
    }
}

data class ProviderNetworkProfile(
    val providerId: ProviderId,
    val displayName: String,
    val apiBaseUrl: String,
    val webBaseUrl: String? = null,
    val imageHosts: Set<String> = emptySet(),
    val allowedHosts: Set<String>,
    val endpoints: List<EndpointProfile>,
    val proxyPolicy: ProxyPolicy = ProxyPolicy.SYSTEM,
    val dnsPolicy: DnsPolicy = DnsPolicy.SYSTEM,
    val fallbackPolicy: FallbackPolicy = FallbackPolicy.DISABLED,
    val healthPath: String = "/v0/subjects",
) {
    init {
        require(displayName.isNotBlank()) { "Provider network display name must not be blank." }
        require(allowedHosts.isNotEmpty()) { "A Provider profile requires an explicit host allowlist." }
        require(endpoints.isNotEmpty()) { "A Provider profile requires at least one endpoint." }
        require(healthPath.startsWith("/") && !healthPath.startsWith("//")) { "Health path must be local to the configured endpoint." }
    }
}

data class NetworkPlatformCapabilities(
    val label: String,
    val supportedProxyPolicies: Set<ProxyPolicy> = setOf(ProxyPolicy.SYSTEM),
    val supportedDnsPolicies: Set<DnsPolicy> = setOf(DnsPolicy.SYSTEM),
    val supportsCustomCaImport: Boolean = false,
    val supportsHtmlFallback: Boolean = false,
)

/** Platform implementations must report actual support; UI must not infer it from profile fields. */
fun interface NetworkPlatformCapabilitiesProvider {
    fun capabilities(): NetworkPlatformCapabilities
}

enum class HostHealthState {
    NETWORK_REACHABLE,
    API_HEALTHY,
    AUTH_REQUIRED,
    RATE_LIMITED,
    BLOCKED_OR_FORBIDDEN,
    INVALID_RESPONSE,
    DNS_FAILURE,
    CONNECTION_TIMEOUT,
    TLS_FAILURE,
    HTTP_ERROR,
    UNREACHABLE,
}

data class HostProbeResult(
    val endpoint: String,
    val state: HostHealthState,
    val httpStatus: Int? = null,
    val elapsedMs: Long? = null,
    val detail: String? = null,
    val testedAtEpochMs: Long,
)

/** Validates origins before they are persisted or probed. Credentials and URL paths are rejected. */
object ProviderNetworkProfileValidator {
    fun normalizeHost(host: String): String = host.trim().lowercase().trimEnd('.')

    fun validate(profile: ProviderNetworkProfile): ProviderNetworkProfile {
        val allowed = profile.allowedHosts.map(::normalizeHost).filter(String::isNotBlank).toSet()
        require(allowed.isNotEmpty()) { "The Provider host allowlist is empty." }
        val endpoints = profile.endpoints.map { endpoint ->
            val normalized = validateOrigin(endpoint.baseUrl, allowed)
            endpoint.copy(baseUrl = normalized)
        }
        require(endpoints.map { it.id }.distinct().size == endpoints.size) { "Endpoint IDs must be unique." }
        require(endpoints.map { it.baseUrl }.distinct().size == endpoints.size) { "Endpoint URLs must be unique." }
        require(endpoints.any { it.enabled }) { "At least one endpoint must be enabled." }
        val api = validateOrigin(profile.apiBaseUrl, allowed)
        require(endpoints.any { it.enabled && it.baseUrl == api }) {
            "API Base URL must match an enabled endpoint in this Provider profile."
        }
        val web = profile.webBaseUrl?.let { validateOrigin(it, profile.allowedHosts.map(::normalizeHost).toSet()) }
        val images = profile.imageHosts.map(::normalizeHost).toSet()
        require(images.all { it in allowed }) { "Image hosts must be included in the Provider allowlist." }
        return profile.copy(
            apiBaseUrl = api,
            webBaseUrl = web,
            allowedHosts = allowed,
            imageHosts = images,
            endpoints = endpoints,
        )
    }

    fun validateOrigin(raw: String, allowedHosts: Set<String>): String {
        val value = raw.trim().trimEnd('/')
        require(value.startsWith("https://", ignoreCase = true)) { "Only HTTPS endpoints are allowed." }
        val parsed = Url(value)
        require(parsed.protocol.name == "https" && parsed.host.isNotBlank()) { "Endpoint URL is invalid." }
        require(parsed.user.isNullOrEmpty() && parsed.password.isNullOrEmpty()) { "Endpoint URL must not contain credentials." }
        require(parsed.encodedPath.isEmpty() || parsed.encodedPath == "/") { "Endpoint must be an origin without a path." }
        require(parsed.parameters.isEmpty() && parsed.fragment.isEmpty()) { "Endpoint must not contain query parameters or fragments." }
        val host = normalizeHost(parsed.host)
        require(host in allowedHosts.map(::normalizeHost).toSet()) { "Endpoint host is not in this Provider's allowlist." }
        val port = if (parsed.port == 443) "" else ":${parsed.port}"
        return "https://$host$port"
    }
}
