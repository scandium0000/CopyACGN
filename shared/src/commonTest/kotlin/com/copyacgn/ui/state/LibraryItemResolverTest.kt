package com.copyacgn.ui.state

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.model.WorkSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryItemResolverTest {
    @Test
    fun savedAnimeAppearsEvenWhenItIsNotInTheCurrentCatalogPage() {
        val anime = WorkSummary(
            id = ContentId("yinghua:anime-100"),
            type = ContentType.ANIME,
            title = "Saved Anime",
            coverUrl = "https://example.test/saved-anime.jpg",
        )
        val entry = LibraryEntry(
            contentId = anime.id,
            addedAtEpochMs = 100,
            summary = anime,
        )

        val items = resolveLibraryItems(
            library = listOf(entry),
            catalog = emptyList(),
            progress = emptyMap(),
            selectedType = ContentType.ANIME,
        )

        assertEquals(1, items.size)
        assertEquals(anime, items.single().work)
        assertEquals(entry, items.single().entry)
    }

    @Test
    fun selectedContentTypeStillFiltersSavedShelfItems() {
        val anime = WorkSummary(
            id = ContentId("yinghua:anime-101"),
            type = ContentType.ANIME,
            title = "Saved Anime",
        )

        val items = resolveLibraryItems(
            library = listOf(LibraryEntry(anime.id, addedAtEpochMs = 100, summary = anime)),
            catalog = emptyList(),
            progress = emptyMap(),
            selectedType = ContentType.MANGA,
        )

        assertTrue(items.isEmpty())
    }
}
