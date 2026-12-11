// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.MangaPage
import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.VolumeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderDownloadRequestFactoryTest {
    private val contentId = ContentId("copymanga:manga:12345")

    @Test
    fun mangaChapterPreservesPageOrderAndBuildsCbzResources() {
        val chapter = MangaChapterContent(
            chapterId = ChapterId("chapter-7"),
            title = "第七话",
            pages = listOf(
                MangaPage("p1", 0, "https://cdn.example.test/p1.webp"),
                MangaPage("p2", 1, "https://cdn.example.test/p2.jpg"),
            ),
        )

        val request = ReaderDownloadRequestFactory.mangaChapter(
            contentId, "copymanga", "测试漫画", chapter, sourceDownloadAllowed = true,
        )

        assertEquals(DownloadPackage.CBZ, request.packageType)
        assertEquals(DownloadContentType.MANGA, request.contentType)
        assertTrue(request.downloadPermissionConfirmed)
        assertEquals(listOf("0001.webp", "0002.jpg"), request.resources.map { it.fileName })
        assertEquals(listOf("image/webp", "image/jpeg"), request.resources.map { it.mimeType })
    }

    @Test
    fun mangaFactoryRejectsUnconfirmedSourcePermission() {
        val chapter = MangaChapterContent(
            chapterId = ChapterId("chapter-1"),
            title = "第一话",
            pages = listOf(MangaPage("p1", 0, "https://cdn.example.test/p1.jpg")),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ReaderDownloadRequestFactory.mangaChapter(
                contentId, "copymanga", "测试漫画", chapter, sourceDownloadAllowed = false,
            )
        }
    }

    @Test
    fun novelFactoryCreatesXhtmlAndImageAssets() {
        val volume = NovelVolumeContent(
            volumeId = VolumeId("volume-1"),
            title = "第一卷",
            blocks = listOf(
                NovelContentBlock.Heading("h1", "序章", 0, 0),
                NovelContentBlock.Paragraph("p1", "正文 <内容>\n第二行", 0),
                NovelContentBlock.Illustration("img1", "https://cdn.example.test/cover.png", "插图", 10),
            ),
        )

        val request = ReaderDownloadRequestFactory.novelVolume(
            contentId, "copymanga", "测试轻小说", "作者", volume, sourceDownloadAllowed = true,
            coverUrl = "https://cdn.example.test/book-cover.jpg",
        )

        assertEquals(DownloadPackage.EPUB, request.packageType)
        assertEquals(DownloadContentType.LIGHT_NOVEL, request.contentType)
        assertEquals("application/xhtml+xml", request.resources.first().mimeType)
        assertTrue(request.resources.first().textContent!!.contains("正文 &lt;内容&gt;<br/>第二行"))
        assertEquals("OEBPS/Images/cover.jpg", request.resources[1].fileName)
        assertTrue(request.resources[1].isCover)
        assertEquals("OEBPS/Images/illustration-001.png", request.resources[2].fileName)
        assertEquals("image/png", request.resources[2].mimeType)
    }

    @Test
    fun novelFactoryRejectsLockedVolumeAndUnconfirmedPermission() {
        val locked = NovelVolumeContent(
            volumeId = VolumeId("volume-locked"),
            title = "锁定卷",
            isLocked = true,
        )
        assertThrows(IllegalArgumentException::class.java) {
            ReaderDownloadRequestFactory.novelVolume(
                contentId, "copymanga", "测试轻小说", "作者", locked, sourceDownloadAllowed = true,
            )
        }
        val unlocked = locked.copy(isLocked = false)
        assertThrows(IllegalArgumentException::class.java) {
            ReaderDownloadRequestFactory.novelVolume(
                contentId, "copymanga", "测试轻小说", "作者", unlocked, sourceDownloadAllowed = false,
            )
        }
    }

    @Test
    fun animeFactoryAcceptsOnlyDirectMp4AndRequiresPermission() {
        val request = ReaderDownloadRequestFactory.animeEpisode(
            ContentId("yinghua:anime:999"), "yinghua", "测试动漫", "第一集",
            "https://media.example.test/episode.mp4?token=short-lived", sourceDownloadAllowed = true,
        )
        assertEquals(DownloadPackage.MP4, request.packageType)
        assertEquals("video/mp4", request.resources.single().mimeType)
        assertTrue(request.downloadPermissionConfirmed)
        assertThrows(IllegalArgumentException::class.java) {
            ReaderDownloadRequestFactory.animeEpisode(
                ContentId("yinghua:anime:999"), "yinghua", "测试动漫", "第一集",
                "https://media.example.test/master.m3u8", sourceDownloadAllowed = true,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReaderDownloadRequestFactory.animeEpisode(
                ContentId("yinghua:anime:999"), "yinghua", "测试动漫", "第一集",
                "https://media.example.test/episode.mp4", sourceDownloadAllowed = false,
            )
        }
    }
}
