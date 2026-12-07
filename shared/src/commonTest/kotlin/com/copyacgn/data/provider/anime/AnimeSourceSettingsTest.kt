package com.copyacgn.data.provider.anime

import com.copyacgn.data.provider.copymanga.CopyMangaMirrorSettingsStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AnimeSourceSettingsTest {
    @Test
    fun defaultSourceIsTheRegisteredYinghuaAdapter() {
        val store = AnimeSourceSettingsStore(setOf(
            AnimeSourceCatalog.YINGHUA_ID,
            AnimeSourceCatalog.BANGUMI_ID,
        ))
        assertEquals(AnimeSourceCatalog.YINGHUA_ID, store.state.value.sourceId)
    }

    @Test
    fun animeProviderSelectionIsIndependentOfMangaMirrorSelection() {
        val store = AnimeSourceSettingsStore(setOf(
            AnimeSourceCatalog.YINGHUA_ID,
            AnimeSourceCatalog.BANGUMI_ID,
        ))
        val mangaMirrors = CopyMangaMirrorSettingsStore()
        mangaMirrors.selectMangaMirror("mapi-hotmangasg")

        store.selectSource(AnimeSourceCatalog.BANGUMI_ID)

        assertEquals(AnimeSourceCatalog.BANGUMI_ID, store.state.value.sourceId)
        assertEquals("mapi-hotmangasg", mangaMirrors.state.value.mapiMirrorId)
    }

    @Test
    fun unregisteredWebsiteCandidatesCannotBeSelected() {
        val store = AnimeSourceSettingsStore(setOf(AnimeSourceCatalog.YINGHUA_ID))
        assertFailsWith<IllegalArgumentException> { store.selectSource("age") }
        assertFailsWith<IllegalArgumentException> { store.selectSource("anime1") }
    }
}
