package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.VolumeId
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CopyMangaReadingContentProviderTest {
    @Test
    fun providerFetchesAndMapsMangaChapterPages() = runTest {
        val requestedPaths = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedPaths += request.url.encodedPath
            assertEquals("/api/v3/comic/story/chapter/chapter-1", request.url.encodedPath)
            respond(
                """{"code":200,"message":"ok","results":{"chapter":{"uuid":"chapter-1","name":"第一话","prev":"chapter-0","next":"chapter-2","is_long":false,"contents":[{"url":"https://cdn.example.org/2.webp"},{"url":"https://cdn.example.org/1.webp"}],"words":[2,1]}}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }

        val result = provider.mangaChapterContent(
            ContentId("copymanga:manga:story"),
            ChapterId("chapter-1"),
        )

        assertEquals(listOf("https://cdn.example.org/1.webp", "https://cdn.example.org/2.webp"), result.pages.map { it.imageUrl })
        assertEquals("chapter-0", result.previousChapterId?.value)
        assertEquals("chapter-2", result.nextChapterId?.value)
        assertEquals(1, requestedPaths.size)
        provider.close()
    }

    @Test
    fun providerFetchesNovelTextAndDoesNotFetchLockedVolumes() = runTest {
        val requestedPaths = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedPaths += "${request.url.host}${request.url.encodedPath}"
            when (request.url.encodedPath) {
                "/api/v3/book/book/volume/volume-1" -> respond(
                    """{"code":200,"message":"ok","results":{"is_lock":false,"volume":{"id":"volume-1","name":"第一卷","prev":"volume-0","next":"volume-2","txt_addr":"https://cdn.example.org/volume.txt","txt_encoding":"UTF-8","contents":[{"name":"第一章","content_type":1,"start_lines":0,"end_lines":2}]}}}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/volume.txt" -> respond("第一段正文\n第二段正文", headers = headersOf(HttpHeaders.ContentType, "text/plain; charset=utf-8"))
                "/api/v3/book/book/volume/locked" -> respond(
                    """{"code":200,"message":"ok","results":{"is_lock":true,"volume":{"id":"locked","name":"锁定卷"}}}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> error("Unexpected reading request: ${request.url}")
            }
        }
        val provider = CopyMangaProvider(HttpClient(engine)) { 1_000L }

        val volume = provider.novelVolumeContent(
            ContentId("copymanga:novel:book"),
            VolumeId("volume-1"),
        )
        assertEquals("第一卷", volume.title)
        assertEquals("第一段正文", (volume.blocks[1] as com.copyacgn.domain.model.NovelContentBlock.Paragraph).text)
        assertEquals("volume-0", volume.previousVolumeId?.value)

        val locked = provider.novelVolumeContent(
            ContentId("copymanga:novel:book"),
            VolumeId("locked"),
        )
        assertTrue(locked.isLocked)
        assertTrue(locked.blocks.isEmpty())
        assertEquals(3, requestedPaths.size)
        assertTrue(requestedPaths.none { it.contains("locked") && it.startsWith("cdn.example.org") })
        provider.close()
    }
}
