// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider.anime

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnimeLocalSearchTest {
    @Test
    fun localSearchNormalizesCaseFullWidthCharactersAndPunctuation() {
        val works = listOf(
            anime("spy-family", "SPY×FAMILY"),
            anime("other", "其他作品"),
        )

        val result = AnimeLocalSearch.match("ＳＰＹ family", works, limit = 10)

        assertEquals(listOf("spy-family"), result.map { it.id.value })
    }

    @Test
    fun localSearchRanksExactAndPrefixMatchesBeforeApproximateMatches() {
        val works = listOf(
            anime("typo", "海贼玉"),
            anime("prefix", "海贼王特别篇"),
            anime("exact", "海贼王"),
        )

        val result = AnimeLocalSearch.match("海贼王", works, limit = 10)

        assertEquals(listOf("exact", "prefix", "typo"), result.map { it.id.value })
    }

    @Test
    fun localSearchFindsSingleCharacterTypoButRejectsUnrelatedAndNonAnimeItems() {
        val works = listOf(
            anime("near", "鬼灭之刃"),
            anime("unrelated", "天气之子"),
            WorkSummary(
                id = ContentId("copymanga:manga:1"),
                type = ContentType.MANGA,
                title = "鬼灭之刃漫画版",
            ),
        )

        val result = AnimeLocalSearch.match("鬼灭之仞", works, limit = 10)

        assertEquals(listOf("near"), result.map { it.id.value })
    }

    @Test
    fun localSearchDoesNotReturnResultsForBlankOrUnrelatedQueries() {
        val works = listOf(anime("spy", "SPY×FAMILY"))

        assertTrue(AnimeLocalSearch.match("   ", works, 10).isEmpty())
        assertTrue(AnimeLocalSearch.match("完全不相关的检索词", works, 10).isEmpty())
    }

    private fun anime(id: String, title: String) = WorkSummary(
        id = ContentId(id),
        type = ContentType.ANIME,
        title = title,
    )
}
