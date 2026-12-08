package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.provider.ProviderException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class CopyMangaReadingContentParserTest {
    @Test
    fun mangaPagesFollowWordOrderAndExposeStableNavigationMetadata() {
        val response = Json.parseToJsonElement(
            """{
                "chapter": {
                    "uuid": "chapter-7",
                    "name": "第七话",
                    "prev": "chapter-6",
                    "next": "chapter-8",
                    "is_long": true,
                    "contents": [
                        {"url": "https://cdn.example.org/page-2.webp"},
                        {"url": "https://cdn.example.org/page-1.webp"},
                        {"url": "https://cdn.example.org/page-3.webp"}
                    ],
                    "words": [20, 10, 30]
                }
            }""".trimIndent(),
        ).jsonObject

        val result = CopyMangaJsonParser.parseMangaChapterContent(response, ChapterId("requested-id"))

        assertEquals("chapter-7", result.chapterId.value)
        assertEquals("第七话", result.title)
        assertEquals("chapter-6", result.previousChapterId?.value)
        assertEquals("chapter-8", result.nextChapterId?.value)
        assertTrue(result.isLongStrip)
        assertEquals(
            listOf(
                "https://cdn.example.org/page-1.webp",
                "https://cdn.example.org/page-2.webp",
                "https://cdn.example.org/page-3.webp",
            ),
            result.pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1, 2), result.pages.map { it.index })
        assertEquals(listOf("chapter-7:page:0", "chapter-7:page:1", "chapter-7:page:2"), result.pages.map { it.id })
    }

    @Test
    fun mangaParserRejectsInsecureOrMissingPageUrls() {
        val response = Json.parseToJsonElement(
            """{"chapter":{"uuid":"chapter-1","name":"第一话","contents":[{"url":"http://cdn.example.org/page.jpg"}]}}""",
        ).jsonObject

        val error = assertFailsWith<ProviderException> {
            CopyMangaJsonParser.parseMangaChapterContent(response, ChapterId("chapter-1"))
        }
        assertEquals(ProviderException.Reason.INVALID_DATA, error.reason)
        assertFalse(error.allowEndpointFailover)
    }

    @Test
    fun volumeMetadataParserPreservesNavigationEncodingAndLockState() {
        val response = Json.parseToJsonElement(
            """{
                "is_lock": false,
                "volume": {
                    "id": "volume-5",
                    "name": "第五卷",
                    "prev": "volume-4",
                    "next": "volume-6",
                    "txt_addr": "https://cdn.example.org/volume-5.txt",
                    "txt_encoding": "GB18030",
                    "contents": [
                        {"name": "第一章", "content_type": 1, "start_lines": 0, "end_lines": 12},
                        {"name": "插图", "content_type": 2, "content": "https://cdn.example.org/image.webp"}
                    ]
                }
            }""".trimIndent(),
        ).jsonObject

        val metadata = CopyMangaJsonParser.parseNovelVolumeMetadata(response, VolumeId("requested-volume"))
        assertEquals("volume-5", metadata.volumeId)
        assertEquals("第五卷", metadata.volumeName)
        assertEquals("volume-4", metadata.previousVolumeId)
        assertEquals("volume-6", metadata.nextVolumeId)
        assertEquals("GB18030", metadata.encoding)
        assertEquals("https://cdn.example.org/volume-5.txt", metadata.textUrl)
        assertEquals("https://cdn.example.org/image.webp", metadata.entries[1].imageUrl)
        assertFalse(metadata.isLocked)

        val lockedResponse = Json.parseToJsonElement(
            """{"is_lock":1,"volume":{"id":"locked","name":"锁定卷"}}""",
        ).jsonObject
        val locked = CopyMangaJsonParser.parseNovelVolumeMetadata(lockedResponse, VolumeId("fallback"))
        assertTrue(locked.isLocked)
        assertEquals("", locked.textUrl)
    }

    @Test
    fun novelParserBuildsHeadingsParagraphsAndIllustrationsWithStableAnchors() {
        val metadata = CopyNovelVolumeMetadata(
            volumeId = "volume-3",
            volumeName = "第三卷",
            previousVolumeId = "volume-2",
            nextVolumeId = "volume-4",
            textUrl = "https://cdn.example.org/volume-3.txt",
            encoding = "UTF-8",
            isLocked = false,
            entries = listOf(
                CopyNovelEntry("序章", 1, startLine = 0, endLine = 2),
                CopyNovelEntry("插图", 2, imageUrl = "https://cdn.example.org/illustration.webp"),
                CopyNovelEntry("第一章", 1, startLine = 2, endLine = 3),
            ),
        )

        val content = CopyMangaNovelTextParser.parse(
            metadata,
            "Hello &#20320;\nSecond &#x1F680;\nLast line",
        )

        assertEquals("volume-3", content.volumeId.value)
        assertEquals("volume-2", content.previousVolumeId?.value)
        assertEquals("volume-4", content.nextVolumeId?.value)
        assertFalse(content.isLocked)
        assertIs<NovelContentBlock.Heading>(content.blocks[0])
        assertEquals("Hello 你", (content.blocks[1] as NovelContentBlock.Paragraph).text)
        assertEquals("Second 🚀", (content.blocks[2] as NovelContentBlock.Paragraph).text)
        assertIs<NovelContentBlock.Illustration>(content.blocks[3])
        assertEquals("https://cdn.example.org/illustration.webp", (content.blocks[3] as NovelContentBlock.Illustration).imageUrl)
        assertEquals("Last line", (content.blocks[5] as NovelContentBlock.Paragraph).text)
        assertEquals(content.blocks.size, content.blocks.map { it.anchor }.distinct().size)
        assertTrue(content.blocks.zipWithNext().all { (left, right) -> left.characterOffset <= right.characterOffset })
    }

    @Test
    fun lockedNovelVolumeDoesNotExposeAnyBlocks() {
        val metadata = CopyNovelVolumeMetadata(
            volumeId = "locked-volume",
            volumeName = "锁定分卷",
            previousVolumeId = null,
            nextVolumeId = null,
            textUrl = "",
            encoding = "UTF-8",
            isLocked = true,
            entries = emptyList(),
        )

        val content = CopyMangaNovelTextParser.parse(metadata, "")
        assertTrue(content.isLocked)
        assertTrue(content.blocks.isEmpty())
    }

    @Test
    fun numericReferencesPreserveInvalidCodepointsAndSupportSupplementaryCharacters() {
        assertEquals("甲🚀&#xD800;", CopyMangaNovelTextParser.decodeNumericReferences("甲&#x1F680;&#xD800;"))
    }
}
