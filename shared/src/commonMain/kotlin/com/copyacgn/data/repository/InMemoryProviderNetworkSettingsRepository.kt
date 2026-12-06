package com.copyacgn.data.repository

import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.network.ProviderNetworkProfile
import com.copyacgn.domain.network.ProviderNetworkProfileValidator
import com.copyacgn.domain.repository.ProviderNetworkSettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** In-memory first-stage storage. Persistent storage belongs to the later SQLDelight milestone. */
class InMemoryProviderNetworkSettingsRepository(
    initialProfiles: Iterable<ProviderNetworkProfile> = emptyList(),
) : ProviderNetworkSettingsRepository {
    private val mutex = Mutex()
    private val initial = initialProfiles.toList()
    private val profiles = initial.associate { profile ->
        val validated = ProviderNetworkProfileValidator.validate(profile)
        validated.providerId to validated
    }.toMutableMap().also { indexed ->
        require(indexed.size == initial.size) { "Provider network profiles must have unique Provider IDs." }
    }

    override suspend fun get(providerId: ProviderId): ProviderNetworkProfile? = mutex.withLock {
        profiles[providerId]
    }

    override suspend fun save(profile: ProviderNetworkProfile) {
        val validated = ProviderNetworkProfileValidator.validate(profile)
        mutex.withLock { profiles[validated.providerId] = validated }
    }

    override suspend fun getAll(): List<ProviderNetworkProfile> = mutex.withLock {
        profiles.values.sortedBy { it.displayName }
    }
}
