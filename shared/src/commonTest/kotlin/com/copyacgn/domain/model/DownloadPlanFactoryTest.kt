// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DownloadPlanFactoryTest {
    @Test
    fun mangaPlanKeepsPageOrderAndUsesCbz() {
        val plan = DownloadPlanFactory.mangaChapter(
            contentId = ContentId("copymanga:manga:demo"),
            sourceId = "copymanga",
            workTitle = "测试漫画",
            chapter = MangaChapterContent(
                chapterId = ChapterId("chapter-1"),
                title = "第 1 话",
                pages = listOf(
                    MangaPage("p1", 0, "https://cdn.example/001.webp"),
                    MangaPage("p2", 1, "https://cdn.example/002.jpg"),
                ),
            ),
        )
        assertEquals(DownloadFormat.CBZ, plan.outputFormat)
        assertEquals(listOf("0001.webp", "0002.jpg"), plan.resources.map { it.fileName })
    }

    @Test
    fun novelPlanCreatesEpubChapterAndPreservesIllustrations() {
        val volume = NovelVolumeContent(
            volumeId = VolumeId("volume-1"),
            title = "第一卷",
            blocks = listOf(
                NovelContentBlock.Heading("h1", "序章", 0, 0),
                NovelContentBlock.Paragraph("p1", "正文内容", 1),
                NovelContentBlock.Illustration("i1", "https://cdn.example/illust.png", "插图", 2),
            ),
        )
        val plan = DownloadPlanFactory.novelVolume(
            contentId = ContentId("copymanga:novel:demo"),
            sourceId = "copymanga",
            workTitle = "测试轻小说",
            author = "作者",
            volume = volume,
            coverUrl = "https://cdn.example/cover.jpg",
        )
        assertEquals(DownloadFormat.EPUB, plan.outputFormat)
        assertEquals("OEBPS/Text/volume-volume-1.xhtml", plan.resources.first().fileName)
        assertTrue(plan.resources.any { it.isCover })
        assertTrue(
            plan.resources.any {
                it.fileName.endsWith("illustration-001.png") && it.url == "https://cdn.example/illust.png"
            },
        )
    }

    @Test
    fun animePlanRequiresHttpsAndCarriesOrdinaryHeaders() {
        val plan = DownloadPlanFactory.animeHls(
            contentId = ContentId("yinghua:anime:demo"),
            sourceId = "yinghua",
            workTitle = "测试动漫",
            episodeTitle = "第 1 集",
            manifestUrl = "https://cdn.example/video/index.m3u8?token=sample",
            requestHeaders = mapOf("Referer" to "https://example.test/"),
            expiresAtEpochMs = 1_900_000_000_000L,
        )
        assertEquals(DownloadFormat.MP4, plan.outputFormat)
        assertEquals("https://cdn.example/video/index.m3u8?token=sample", plan.hlsManifestUrl)
        assertEquals("https://example.test/", plan.requestHeaders["Referer"])
        val extensionlessSakuraManifest = DownloadPlanFactory.animeHls(
            contentId = ContentId("yinghua:anime:demo"),
            sourceId = "yinghua",
            workTitle = "测试动漫",
            episodeTitle = "第 2 集",
            manifestUrl = "https://v.lzcdn31.com/20261006/12387_edf6/manifest",
            requestHeaders = mapOf("Referer" to "https://player.example/embed/"),
        )
        assertEquals("https://v.lzcdn31.com/20261006/12387_edf6/manifest", extensionlessSakuraManifest.hlsManifestUrl)
        assertFailsWith<IllegalArgumentException> {
            DownloadPlanFactory.animeHls(
                ContentId("yinghua:anime:demo"), "yinghua", "测试动漫", "第 1 集",
                "http://cdn.example/video/index.m3u8", emptyMap(),
            )
        }
    }
}
