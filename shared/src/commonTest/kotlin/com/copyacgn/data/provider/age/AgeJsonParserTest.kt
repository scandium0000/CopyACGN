package com.copyacgn.data.provider.age

import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.provider.ProviderException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class AgeJsonParserTest {
    @Test
    fun catalogMapsAgeSnakeCaseFieldsAndBuildsPageCursor() {
        val page = AgeJsonParser.parseCatalog(
            """{"total":49,"videos":[{"id":20260286,"name":"AGE作品","cover":"https://cdn.example/cover.jpg","uptodate":"第2集","premiere":"2026-10-08","type":"TV","tags_arr":["奇幻"]}]}""",
            pageSize = 24,
            pageNumber = 1,
        )

        assertEquals("age:anime:20260286", page.items.single().id.value)
        assertEquals("AGE作品", page.items.single().title)
        assertEquals("https://cdn.example/cover.jpg", page.items.single().coverUrl)
        assertEquals("2", page.nextCursor)
    }

    @Test
    fun searchUnwrapsDataEnvelopeAndRecognizesPascalCaseAlternative() {
        val page = AgeJsonParser.parseSearch(
            """{"code":200,"data":{"total":1,"totalPage":1,"videos":[{"AID":20260001,"Title":"首页式字段","PicSmall":"https://cdn.example/a.jpg"}]}}""",
            pageSize = 24,
            pageNumber = 1,
        )

        assertEquals("age:anime:20260001", page.items.single().id.value)
        assertEquals("首页式字段", page.items.single().title)
        assertEquals(null, page.nextCursor)
    }

    @Test
    fun emptySearchArrayIsAValidNoResultsResponse() {
        assertEquals(
            emptyList(),
            AgeJsonParser.parseSearch("""{"code":200,"data":[]}""", pageSize = 20, pageNumber = 1).items,
        )
        assertEquals(
            emptyList(),
            AgeJsonParser.parseSearch("""{"code":200,"data":{"total":0,"totalPage":0,"videos":[]}}""", pageSize = 20, pageNumber = 1).items,
        )
    }

    @Test
    fun detailMapsEpisodeLabelsButNeverExposesPlaylistAddresses() {
        val detail = AgeJsonParser.parseDetail(
            """{"video":{"id":20260286,"name":"AGE详情","intro_clean":"简介","status":"连载","plot_arr":["校园","奇幻"],"playlists":{"bfzym3u8":[["第01集","https://media.example/secret.m3u8"],["第02集","age_encrypted_token"]],"ffm3u8":[["第1集","opaque"]]}}}""",
            "20260286",
        )

        val structure = detail.structure as ContentStructure.Anime
        assertEquals(2, structure.lines.size)
        assertEquals(listOf("线路 1", "线路 2"), structure.lines.map { it.title })
        assertEquals(listOf("bfzym3u8", "ffm3u8"), structure.lines.map { it.providerKey })
        assertEquals(listOf("第01集", "第02集", "第1集"), structure.episodes.map { it.title })
        assertEquals(listOf(structure.lines[0].id, structure.lines[0].id, structure.lines[1].id), structure.episodes.map { it.lineId })
        assertFalse(structure.episodes.any { it.id.value.contains("secret") || it.title.contains("https://") })
        assertEquals("简介", detail.description)
    }

    @Test
    fun playbackResolutionSelectsTheRequestedPublicDirectPlaylistUrl() {
        val source = AgeJsonParser.parsePlayback(
            """{"video":{"id":20260286,"name":"AGE","playlists":{"bfzym3u8":[["第01集","https://cdn.example/one.m3u8"],["第02集","https://cdn.example/two.m3u8"]],"ffm3u8":[["第1集","https://cdn.example/alternate.mpd"]]}}}""",
            expectedWorkId = "20260286",
            lineNumber = 2,
            episodeNumber = 1,
        )
        assertEquals("https://cdn.example/alternate.mpd", source.uri)
        assertEquals(com.copyacgn.domain.model.PlaybackProtocol.DASH, source.protocol)
    }

    @Test
    fun playbackResolutionRejectsOpaquePlaylistTokens() {
        assertFailsWith<ProviderException> {
            AgeJsonParser.parsePlayback(
                """{"video":{"id":20260286,"playlists":{"bfzym3u8":[["第01集","opaque_age_token"]]}}}""",
                expectedWorkId = "20260286",
                lineNumber = 1,
                episodeNumber = 1,
            )
        }
    }

    @Test
    fun invalidEnvelopeAndMismatchedDetailIdAreRejected() {
        assertFailsWith<ProviderException> {
            AgeJsonParser.parseCatalog("<html>blocked</html>", pageSize = 24, pageNumber = 1)
        }
        assertFailsWith<ProviderException> {
            AgeJsonParser.parseDetail("""{"video":{"id":2,"name":"wrong"}}""", "1")
        }
        assertFailsWith<ProviderException> {
            AgeJsonParser.parseCatalog("""{"total":0}""", pageSize = 24, pageNumber = 1)
        }
        assertFailsWith<ProviderException> {
            AgeJsonParser.parseSearch("""{"data":{"total":0}}""", pageSize = 24, pageNumber = 1)
        }
    }
}
