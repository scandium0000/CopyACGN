package com.copyacgn.data.repository

import com.copyacgn.data.provider.bangumi.BangumiProvider
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.network.EndpointProfile
import com.copyacgn.domain.network.ProviderNetworkProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ProviderNetworkSettingsRepositoryTest {
    @Test
    fun savingOneProviderDoesNotChangeAnotherProvider() = kotlinx.coroutines.test.runTest {
        val bangumi = BangumiProvider.defaultProfile()
        val other = ProviderNetworkProfile(
            providerId = ProviderId("other"),
            displayName = "Other Provider",
            apiBaseUrl = "https://api.other.test",
            allowedHosts = setOf("api.other.test"),
            endpoints = listOf(EndpointProfile("primary", "https://api.other.test")),
        )
        val repository = InMemoryProviderNetworkSettingsRepository(listOf(bangumi, other))
        val changed = bangumi.copy(
            apiBaseUrl = "https://api.bgm.tv",
            endpoints = listOf(bangumi.endpoints.first().copy(baseUrl = "https://api.bgm.tv")),
        )
        repository.save(changed)
        assertEquals("https://api.other.test", repository.get(other.providerId)?.apiBaseUrl)
        assertNotEquals("https://api.bgm.tv", repository.get(other.providerId)?.apiBaseUrl)
    }
}
