package com.copyacgn.data.provider.omofun

import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.provider.ProviderException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OmoFunHtmlParserTest {
    @Test
    fun searchParsesModuleCardItemsAndIgnoresUnrelatedLinks() {
        val html = """
            <html><body>
              <div class="module-card-item module-item">
                <div class="module-item-pic"><img data-original="//img.example/a.jpg"></div>
                <div class="module-card-item-title"><a href="/vod/detail/12345.html" title="测试番剧">测试番剧</a></div>
              </div>
              <div class="module-card-item module-item"><a href="/vod/detail/not-numeric.html">坏数据</a></div>
            </body></html>
        """.trimIndent()

        val items = OmoFunHtmlParser.parseSummaries(html)
        assertEquals(1, items.size)
        assertEquals("omofun:anime:12345", items.single().id.value)
        assertEquals("测试番剧", items.single().title)
        assertEquals("https://img.example/a.jpg", items.single().coverUrl)
    }

    @Test
    fun detailReadsInfoAndEpisodeLabelsWithoutFollowingEpisodeUrls() {
        val html = """
            <html><body>
              <div class="module-info">
                <div class="module-info-heading"><h1>测试番剧</h1></div>
                <div class="module-info-pic"><img data-original="https://img.example/cover.jpg"></div>
                <div class="module-info-item">年份：2026</div>
                <div class="module-info-item">导演：测试导演</div>
                <div class="module-info-item">主演：测试声优</div>
                <div class="module-info-item">状态：连载</div>
                <div class="module-info-introduction-content">原创简介</div>
              </div>
              <div class="module-play-list">
                <div class="module-play-list-head"><span class="module-play-list-title">主线</span></div>
                <div class="module-play-list-content">
                  <a class="module-play-list-link" href="/vod/play/12345/1/1.html">第1集</a>
                  <a class="module-play-list-link" href="/vod/play/12345/1/2.html">第2集</a>
                </div>
              </div>
              <div class="module-play-list">
                <div class="module-play-list-head"><span class="module-play-list-title">备用线路</span></div>
                <div class="module-play-list-content">
                  <a class="module-play-list-link" href="/vod/play/12345/2/1.html">第1集</a>
                  <a class="module-play-list-link" href="/vod/play/12345/2/2.html">第2集</a>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val detail = OmoFunHtmlParser.parseDetail(html, "12345")
        val structure = detail.structure as ContentStructure.Anime
        assertEquals("测试番剧", detail.summary.title)
        assertEquals("原创简介", detail.description)
        assertEquals("2026", detail.summary.releaseDate)
        assertEquals(listOf("测试导演", "测试声优"), detail.summary.authors)
        assertEquals(listOf("第1集", "第2集", "第1集", "第2集"), structure.episodes.map { it.title })
        assertEquals(2, structure.lines.size)
        assertEquals(listOf("主线", "备用线路"), structure.lines.map { it.title })
        assertEquals(listOf(structure.lines[0].id, structure.lines[0].id, structure.lines[1].id, structure.lines[1].id), structure.episodes.map { it.lineId })
    }

    @Test
    fun alternateEmptySearchMessagesAreNotReportedAsParserFailures() {
        val html = "<html><body><div class=search-empty>很抱歉，未找到您搜索的内容</div></body></html>"
        assertEquals(emptyList(), OmoFunHtmlParser.parseSummaries(html, allowEmpty = true))
        val videoNoResults = "<html><body><p>没有找到与测试关键词相关的视频</p></body></html>"
        assertEquals(emptyList(), OmoFunHtmlParser.parseSummaries(videoNoResults, allowEmpty = true))
        val descriptive = "<html><body><p>没有找到与测试关键词相关的结果</p></body></html>"
        assertEquals(emptyList(), OmoFunHtmlParser.parseSummaries(descriptive, allowEmpty = true))
    }

    @Test
    fun blankSuccessfulSearchBodyIsAcceptedOnlyWhenEmptySearchIsExplicitlyAllowed() {
        assertEquals(emptyList(), OmoFunHtmlParser.parseSummaries("", allowEmpty = true))
        assertFailsWith<ProviderException> { OmoFunHtmlParser.parseSummaries("") }
    }

    @Test
    fun unrelatedHtmlIsNotAcceptedAsEmptySearchOrDetail() {
        assertFailsWith<ProviderException> {
            OmoFunHtmlParser.parseSummaries("<html><body>security check</body></html>", allowEmpty = true)
        }
        assertFailsWith<ProviderException> {
            OmoFunHtmlParser.parseDetail("<html><body><h1>not a detail page</h1></body></html>", "12345")
        }
    }
}
