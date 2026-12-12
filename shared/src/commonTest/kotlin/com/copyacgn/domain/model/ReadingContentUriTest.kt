package com.copyacgn.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReadingContentUriTest {
    @Test
    fun mangaAcceptsHttpsAndAppFileProviderUris() {
        val https = page("https://cdn.example/image.jpg")
        val local = page("content://com.copyacgn.downloadfiles/offline-reader/book/page.jpg")
        assertEquals(https.imageUrl, "https://cdn.example/image.jpg")
        assertEquals(local.imageUrl, "content://com.copyacgn.downloadfiles/offline-reader/book/page.jpg")
    }

    @Test
    fun mangaRejectsFileAndUntrustedContentUris() {
        assertFailsWith<IllegalArgumentException> { page("file:///data/data/app/cache/page.jpg") }
        assertFailsWith<IllegalArgumentException> { page("content://other.app.provider/page.jpg") }
        assertFailsWith<IllegalArgumentException> { page("content://attacker.downloadfiles/page.jpg") }
        assertFailsWith<IllegalArgumentException> { page("http://cdn.example/page.jpg") }
    }

    @Test
    fun novelIllustrationAcceptsOnlySupportedSchemes() {
        NovelVolumeContent(
            volumeId = VolumeId("v1"),
            title = "Offline",
            blocks = listOf(NovelContentBlock.Illustration(
                anchor = "img1",
                imageUrl = "content://com.copyacgn.downloadfiles/offline-reader/book/cover.jpg",
                caption = "Cover",
                characterOffset = 0,
            )),
        )
        assertFailsWith<IllegalArgumentException> {
            NovelVolumeContent(
                volumeId = VolumeId("v2"),
                title = "Unsafe",
                blocks = listOf(NovelContentBlock.Illustration(
                    anchor = "img2",
                    imageUrl = "file:///sdcard/cover.jpg",
                    characterOffset = 0,
                )),
            )
        }
    }

    private fun page(url: String) = MangaPage("page", 0, url)
}
