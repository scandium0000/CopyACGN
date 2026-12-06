package com.copyacgn.domain.network

import com.copyacgn.domain.model.ProviderId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProviderNetworkProfileTest {
    @Test
    fun acceptsOnlyHttpsOriginsInsideTheProviderAllowlist() {
        val profile = ProviderNetworkProfile(
            providerId = ProviderId("example"),
            displayName = "Example",
            apiBaseUrl = "https://api.example.test",
            allowedHosts = setOf("api.example.test"),
            endpoints = listOf(EndpointProfile("primary", "https://api.example.test")),
        )
        assertEquals(profile.apiBaseUrl, ProviderNetworkProfileValidator.validate(profile).apiBaseUrl)
    }

    @Test
    fun rejectsHttpCredentialsPathsAndUnlistedHosts() {
        assertFailsWith<IllegalArgumentException> {
            ProviderNetworkProfileValidator.validateOrigin("http://api.example.test", setOf("api.example.test"))
        }
        assertFailsWith<IllegalArgumentException> {
            ProviderNetworkProfileValidator.validateOrigin("https://user:pass@api.example.test", setOf("api.example.test"))
        }
        assertFailsWith<IllegalArgumentException> {
            ProviderNetworkProfileValidator.validateOrigin("https://api.example.test/private", setOf("api.example.test"))
        }
        assertFailsWith<IllegalArgumentException> {
            ProviderNetworkProfileValidator.validateOrigin("https://other.example.test", setOf("api.example.test"))
        }
    }

    @Test
    fun apiBaseMustReferToAnEnabledConfiguredEndpoint() {
        val profile = ProviderNetworkProfile(
            providerId = ProviderId("example"),
            displayName = "Example",
            apiBaseUrl = "https://api.example.test",
            allowedHosts = setOf("api.example.test", "backup.example.test"),
            endpoints = listOf(EndpointProfile("backup", "https://backup.example.test")),
        )
        assertFailsWith<IllegalArgumentException> { ProviderNetworkProfileValidator.validate(profile) }
    }
}
