package com.copyacgn.data.provider.yinghua

import com.copyacgn.domain.provider.ProviderException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class YinghuaHtmlParserValidationTest {
    @Test
    fun recognizedEmptySearchIsAccepted() {
        assertTrue(
            YinghuaHtmlParser.parseSummaries(
                YinghuaFixtures.emptySearch,
                allowEmpty = true,
            ).isEmpty(),
        )
    }

    @Test
    fun unrelatedHtmlIsNotMistakenForAnEmptySearchResult() {
        val failure = assertFailsWith<ProviderException> {
            YinghuaHtmlParser.parseSummaries(
                """<!doctype html><html><body><main>Security verification</main></body></html>""",
                allowEmpty = true,
            )
        }
        assertEquals(ProviderException.Reason.INVALID_DATA, failure.reason)
    }

    @Test
    fun detailWithoutExpectedMetadataContainerIsRejected() {
        val failure = assertFailsWith<ProviderException> {
            YinghuaHtmlParser.parseDetail(
                """<!doctype html><html><body><h1 class="article-title">Some title</h1></body></html>""",
                expectedWorkId = "71106",
            )
        }
        assertEquals(ProviderException.Reason.INVALID_DATA, failure.reason)
    }

    @Test
    fun detailWithMetadataButWithoutEpisodesCanRepresentAMovie() {
        val html = """
            <!doctype html><html><body>
              <div class="article-content">
                <div class="video_box">
                  <div class="video_info"><h4><strong>名称:</strong>【测试电影】</h4></div>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val detail = YinghuaHtmlParser.parseDetail(html, expectedWorkId = "71106")
        assertEquals("测试电影", detail.summary.title)
        assertTrue((detail.structure as com.copyacgn.domain.model.ContentStructure.Anime).episodes.isEmpty())
    }
}
