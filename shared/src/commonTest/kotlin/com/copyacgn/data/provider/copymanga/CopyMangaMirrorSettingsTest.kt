package com.copyacgn.data.provider.copymanga

import com.copyacgn.data.cloud.NodeHealthTracker
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CopyMangaMirrorSettingsTest {
    @Test
    fun defaultsIncludeEveryRememberedMapiAndApiMirror() {
        assertEquals(6, CopyMangaMirrorCatalog.mapiMirrors.size)
        assertEquals(5, CopyMangaMirrorCatalog.apiMirrors.size)

        val store = CopyMangaMirrorSettingsStore()
        assertEquals(CopyMangaMirrorCatalog.DEFAULT_MAPI_MIRROR_ID, store.state.value.mapiMirrorId)
        assertEquals(CopyMangaMirrorCatalog.DEFAULT_API_MIRROR_ID, store.state.value.apiMirrorId)
    }

    @Test
    fun changingMapiAndApiSelectionsIsIndependent() {
        val store = CopyMangaMirrorSettingsStore()

        store.selectMangaMirror("mapi-hotmangasg")
        assertEquals("mapi-hotmangasg", store.state.value.mapiMirrorId)
        assertEquals(CopyMangaMirrorCatalog.DEFAULT_API_MIRROR_ID, store.state.value.apiMirrorId)

        store.selectApiMirror("api-copy-manga")
        assertEquals("mapi-hotmangasg", store.state.value.mapiMirrorId)
        assertEquals("api-copy-manga", store.state.value.apiMirrorId)
    }

    @Test
    fun unknownMirrorIdsAreRejected() {
        val store = CopyMangaMirrorSettingsStore()
        assertFailsWith<IllegalArgumentException> { store.selectMangaMirror("unregistered-mapi") }
        assertFailsWith<IllegalArgumentException> { store.selectApiMirror("unregistered-api") }
    }

    @Test
    fun selectedMirrorIsTheFirstEndpointAndAllCandidatesRemainAvailableForFallback() {
        val selection = CopyMangaMirrorSelection(
            mapiMirrorId = "mapi-hotmangasg",
            apiMirrorId = "api-copy-manga",
        )

        val mapiChannel = CopyMangaEndpoints.mangaChannel(selection)
        val apiChannel = CopyMangaEndpoints.apiChannel(selection)

        assertEquals("https://mapi.hotmangasg.com", mapiChannel.endpoints.first().normalizedBaseUrl)
        assertEquals(3, mapiChannel.maxCandidates)
        assertEquals(true, mapiChannel.preferFirstEndpoint)
        assertEquals(CopyMangaMirrorCatalog.mapiMirrors.size, mapiChannel.endpoints.size)

        assertEquals("https://api.copy-manga.com", apiChannel.endpoints.first().normalizedBaseUrl)
        assertEquals(3, apiChannel.maxCandidates)
        assertEquals(true, apiChannel.preferFirstEndpoint)
        assertEquals(CopyMangaMirrorCatalog.apiMirrors.size, apiChannel.endpoints.size)
    }

    @Test
    fun selectedMirrorStaysFirstWhileHealthyEvenIfAnotherNodeWasFaster() = runTest {
        val selection = CopyMangaMirrorSelection(mapiMirrorId = "mapi-hotmangasg")
        val channel = CopyMangaEndpoints.mangaChannel(selection)
        val tracker = NodeHealthTracker(clock = { 10_000L })

        tracker.markSuccess(channel.endpoints[0], latencyMs = 900L)
        tracker.markSuccess(channel.endpoints[1], latencyMs = 10L)

        val ordered = tracker.orderedEndpoints(channel)
        assertEquals("https://mapi.hotmangasg.com", ordered.first().normalizedBaseUrl)
        assertEquals(3, ordered.size)
    }
}
