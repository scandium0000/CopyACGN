package com.copyacgn.ui.state

import com.copyacgn.data.network.HostProbe
import com.copyacgn.data.provider.bangumi.BangumiProvider
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.network.HostProbeResult
import com.copyacgn.domain.network.ProviderNetworkProfile
import com.copyacgn.domain.repository.ProviderNetworkSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NetworkToolboxControllerTest {
    @Test
    fun closeCancelsProbeAndClearsLoadingState() = runTest {
        val profile = BangumiProvider.defaultProfile()
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val repository = FakeRepository(listOf(profile))
        val probe = HostProbe {
            started.complete(Unit)
            try {
                awaitCancellation<List<HostProbeResult>>()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val controller = NetworkToolboxController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            repository = repository,
            probe = probe,
        )

        controller.load()
        advanceUntilIdle()
        controller.test()
        runCurrent()
        assertTrue(started.isCompleted)
        assertTrue(controller.state.value.isTesting)

        controller.close()
        runCurrent()

        assertTrue(cancelled.isCompleted)
        assertFalse(controller.state.value.isLoading)
        assertFalse(controller.state.value.isSaving)
        assertFalse(controller.state.value.isTesting)
    }

    @Test
    fun closeCancelsSaveAndClearsSavingState() = runTest {
        val profile = BangumiProvider.defaultProfile()
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val repository = FakeRepository(
            profiles = listOf(profile),
            saveBlock = { _: ProviderNetworkProfile ->
                started.complete(Unit)
                try {
                    awaitCancellation<Unit>()
                } finally {
                    cancelled.complete(Unit)
                }
            },
        )
        val controller = NetworkToolboxController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            repository = repository,
            probe = HostProbe { emptyList() },
        )

        controller.load()
        advanceUntilIdle()
        controller.save()
        runCurrent()
        assertTrue(started.isCompleted)
        assertTrue(controller.state.value.isSaving)

        controller.close()
        runCurrent()

        assertTrue(cancelled.isCompleted)
        assertFalse(controller.state.value.isSaving)
        assertFalse(controller.state.value.isTesting)
    }


    @Test
    fun closeCancelsSettingsLoadAndClearsLoadingState() = runTest {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val repository = object : ProviderNetworkSettingsRepository {
            override suspend fun get(providerId: ProviderId): ProviderNetworkProfile? = null
            override suspend fun save(profile: ProviderNetworkProfile) = Unit
            override suspend fun getAll(): List<ProviderNetworkProfile> {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
        }
        val controller = NetworkToolboxController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            repository = repository,
            probe = HostProbe { emptyList() },
        )

        controller.load()
        runCurrent()
        assertTrue(started.isCompleted)
        assertTrue(controller.state.value.isLoading)

        controller.close()
        runCurrent()

        assertTrue(cancelled.isCompleted)
        assertFalse(controller.state.value.isLoading)
    }

    @Test
    fun failedLoadExposesAnErrorAndStopsLoading() = runTest {
        val repository = object : ProviderNetworkSettingsRepository {
            override suspend fun get(providerId: ProviderId): ProviderNetworkProfile? = null
            override suspend fun save(profile: ProviderNetworkProfile) = Unit
            override suspend fun getAll(): List<ProviderNetworkProfile> {
                error("repository unavailable")
            }
        }
        val controller = NetworkToolboxController(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            repository = repository,
            probe = HostProbe { emptyList() },
        )

        controller.load()
        advanceUntilIdle()

        assertFalse(controller.state.value.isLoading)
        assertEquals("repository unavailable", controller.state.value.loadErrorMessage)
    }

    private class FakeRepository(
        private val profiles: List<ProviderNetworkProfile>,
        private val saveBlock: suspend (ProviderNetworkProfile) -> Unit = {},
    ) : ProviderNetworkSettingsRepository {
        override suspend fun get(providerId: ProviderId): ProviderNetworkProfile? =
            profiles.firstOrNull { it.providerId == providerId }

        override suspend fun save(profile: ProviderNetworkProfile) = saveBlock(profile)

        override suspend fun getAll(): List<ProviderNetworkProfile> = profiles
    }
}
