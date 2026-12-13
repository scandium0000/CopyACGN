package com.copyacgn.data.provider.yinghua

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.provider.ProviderException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YinghuaHtmlParserTest {
    @Test
    fun catalogReadsStableIdsTitlesAndSafeCovers() {
        val items = YinghuaHtmlParser.parseSummaries(YinghuaFixtures.catalog)
        assertEquals(3, items.size)
        assertEquals(ContentId("yinghua:anime:71106"), items[0].id)
        assertEquals("诡异降临：我成了移动庇护所", items[0].title)
        assertEquals("https://img.example.com/cover-a.jpg", items[0].coverUrl)
        assertEquals(ContentType.ANIME, items[0].type)
        assertEquals("名侦探柯南", items[1].title)
        assertNull(items[2].coverUrl)
    }

    @Test
    fun blankSuccessfulSearchBodyIsAValidEmptyResultOnlyWhenAllowed() {
        assertTrue(YinghuaHtmlParser.parseSummaries("", allowEmpty = true).isEmpty())
        val failure = assertFailsWith<ProviderException> { YinghuaHtmlParser.parseSummaries("") }
        assertEquals(ProviderException.Reason.INVALID_DATA, failure.reason)
    }

    @Test
    fun emptySearchIsValidButBrokenCatalogIsNot() {
        assertTrue(YinghuaHtmlParser.parseSummaries(YinghuaFixtures.emptySearch, allowEmpty = true).isEmpty())
        val alternateEmptyState = "<html><body><div class=search-null>很抱歉，未找到您搜索的内容</div></body></html>"
        assertTrue(YinghuaHtmlParser.parseSummaries(alternateEmptyState, allowEmpty = true).isEmpty())
        val descriptiveEmptyState = "<html><body><p>没有找到与测试关键词相关的结果</p></body></html>"
        assertTrue(YinghuaHtmlParser.parseSummaries(descriptiveEmptyState, allowEmpty = true).isEmpty())
        val failure = assertFailsWith<ProviderException> { YinghuaHtmlParser.parseSummaries(YinghuaFixtures.malformed) }
        assertEquals(ProviderException.Reason.INVALID_DATA, failure.reason)
        val blocked = assertFailsWith<ProviderException> {
            YinghuaHtmlParser.parseSummaries("<html><body>security verification required</body></html>", allowEmpty = true)
        }
        assertEquals(ProviderException.Reason.INVALID_DATA, blocked.reason)
    }

    @Test
    fun detailMapsMetadataAndSeparatesPlaybackLinesWithoutClaimingPlayback() {
        val detail = YinghuaHtmlParser.parseDetail(YinghuaFixtures.detail, "71106")
        assertEquals("诡异降临：我成了移动庇护所", detail.summary.title)
        assertEquals(listOf("测试演员A", "测试演员B"), detail.summary.authors)
        assertEquals("https://img.example.com/cover-a.jpg", detail.summary.coverUrl)
        assertEquals("用于解析回归测试的原创剧情简介。", detail.description)
        assertEquals(listOf("中国动漫", "中国大陆", "普通话"), detail.tags)
        val structure = assertIs<ContentStructure.Anime>(detail.structure)
        assertEquals(2, structure.lines.size)
        assertEquals(listOf("播放线路 1", "播放线路 2"), structure.lines.map { it.title })
        assertEquals(3, structure.episodes.size)
        assertEquals(listOf(structure.lines[0].id, structure.lines[0].id, structure.lines[1].id), structure.episodes.map { it.lineId })
        assertEquals(listOf("第1集", "第2集", "线路二 第1集"), structure.episodes.map { it.title })
        assertEquals(listOf(1, 2, 1), structure.episodes.map { it.number })
        assertEquals(listOf("/v/71106-1-1/", "/v/71106-1-2/", "/v/71106-2-1/"), structure.episodes.map { it.providerPath })
        assertTrue(structure.episodes.none { it.id.value.contains("99999") })
    }
}
