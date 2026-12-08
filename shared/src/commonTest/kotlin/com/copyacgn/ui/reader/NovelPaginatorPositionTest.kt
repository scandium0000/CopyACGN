package com.copyacgn.ui.reader

import com.copyacgn.domain.model.NovelContentBlock
import kotlin.test.Test
import kotlin.test.assertEquals

class NovelPaginatorPositionTest {
    private val source = NovelContentBlock.Paragraph(
        anchor = "paragraph:1",
        text = "abcdefghij",
        characterOffset = 100,
    )

    private val pages = listOf(
        NovelPageSlice(
            index = 0,
            blocks = listOf(
                NovelPageBlock.Paragraph(
                    source = source,
                    text = "abcde",
                    characterOffset = 100,
                    isParagraphStart = true,
                    continuesOnNextPage = true,
                ),
            ),
        ),
        NovelPageSlice(
            index = 1,
            blocks = listOf(
                NovelPageBlock.Paragraph(
                    source = source,
                    text = "fghij",
                    characterOffset = 105,
                    isParagraphStart = false,
                    continuesOnNextPage = false,
                ),
            ),
        ),
    )

    @Test
    fun characterOffsetResolvesToTheCorrectFragmentPage() {
        assertEquals(0, NovelPaginator.findPageIndexForPosition(pages, "paragraph:1", 102))
        assertEquals(1, NovelPaginator.findPageIndexForPosition(pages, "paragraph:1", 107))
    }

    @Test
    fun unknownAnchorFallsBackToNearestCharacterPosition() {
        assertEquals(1, NovelPaginator.findPageIndexForPosition(pages, "missing", 108))
        assertEquals(0, NovelPaginator.findPageIndexForPosition(pages, "missing", 5))
    }

    @Test
    fun emptyPagesResolveToPageZero() {
        assertEquals(0, NovelPaginator.findPageIndexForPosition(emptyList(), "paragraph:1", 100))
    }
}
