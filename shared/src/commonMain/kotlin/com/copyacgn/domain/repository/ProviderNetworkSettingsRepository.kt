package com.copyacgn.domain.repository

import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.network.ProviderNetworkProfile

interface ProviderNetworkSettingsRepository {
    suspend fun get(providerId: ProviderId): ProviderNetworkProfile?
    suspend fun save(profile: ProviderNetworkProfile)
    suspend fun getAll(): List<ProviderNetworkProfile>
}
