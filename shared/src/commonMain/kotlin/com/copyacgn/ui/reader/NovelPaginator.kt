package com.copyacgn.ui.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.copyacgn.domain.model.NovelContentBlock

sealed interface NovelPageBlock {
    val anchor: String
    val characterOffset: Int

    data class Heading(
        val source: NovelContentBlock.Heading,
    ) : NovelPageBlock {
        override val anchor: String get() = source.anchor
        override val characterOffset: Int get() = source.characterOffset
    }

    data class Paragraph(
        val source: NovelContentBlock.Paragraph,
        val text: String,
        override val characterOffset: Int,
        val isParagraphStart: Boolean,
        val continuesOnNextPage: Boolean,
        val hasTrailingSpacing: Boolean = false,
    ) : NovelPageBlock {
        override val anchor: String get() = source.anchor
        val endCharacterOffset: Int get() = characterOffset + text.length
    }

    data class Illustration(
        val source: NovelContentBlock.Illustration,
    ) : NovelPageBlock {
        override val anchor: String get() = source.anchor
        override val characterOffset: Int get() = source.characterOffset
    }
}

data class NovelPageSlice(
    val index: Int,
    val blocks: List<NovelPageBlock>,
) {
    val firstAnchor: String get() = blocks.firstOrNull()?.anchor.orEmpty()
    val firstCharacterOffset: Int get() = blocks.firstOrNull()?.characterOffset ?: 0
}

/**
 * Paginates with the same Compose TextMeasurer, width and text styles used by the visible reader.
 * It deliberately does not estimate CJK characters-per-line or reserve guessed toolbar heights.
 */
object NovelPaginator {
    fun paginate(
        blocks: List<NovelContentBlock>,
        contentWidthPx: Int,
        contentHeightPx: Int,
        textMeasurer: TextMeasurer,
        paragraphStyle: TextStyle,
        headingStyle: TextStyle,
        paragraphSpacingPx: Float,
        headingSpacingPx: Float,
    ): List<NovelPageSlice> {
        if (blocks.isEmpty()) return emptyList()
        val width = contentWidthPx.coerceAtLeast(1)
        val pageHeight = contentHeightPx.coerceAtLeast(1).toFloat()
        val pages = mutableListOf<NovelPageSlice>()
        var pageBlocks = mutableListOf<NovelPageBlock>()
        var usedHeight = 0f

        fun flushPage() {
            if (pageBlocks.isNotEmpty()) {
                pages += NovelPageSlice(index = pages.size, blocks = pageBlocks.toList())
                pageBlocks = mutableListOf()
                usedHeight = 0f
            }
        }

        fun appendMeasured(block: NovelPageBlock, heightPx: Float) {
            val measuredHeight = heightPx.coerceAtLeast(1f)
            if (pageBlocks.isNotEmpty() && usedHeight + measuredHeight > pageHeight) flushPage()
            pageBlocks += block
            usedHeight += measuredHeight
        }

        for (block in blocks) {
            when (block) {
                is NovelContentBlock.Heading -> {
                    val layout = measure(
                        text = block.title,
                        style = headingStyle,
                        widthPx = width,
                        textMeasurer = textMeasurer,
                    )
                    appendMeasured(
                        NovelPageBlock.Heading(block),
                        layout.size.height.toFloat() + headingSpacingPx.coerceAtLeast(0f),
                    )
                }

                is NovelContentBlock.Paragraph -> {
                    if (block.text.isEmpty()) continue
                    val firstLineIndent = paragraphStyle.fontSize * 2f
                    val measuredStyle = paragraphStyle.copy(
                        textIndent = TextIndent(firstLine = firstLineIndent, restLine = 0.sp),
                    )
                    val layout = measure(
                        text = block.text,
                        style = measuredStyle,
                        widthPx = width,
                        textMeasurer = textMeasurer,
                    )
                    appendParagraph(
                        source = block,
                        layout = layout,
                        pageHeightPx = pageHeight,
                        paragraphSpacingPx = paragraphSpacingPx.coerceAtLeast(0f),
                        pageBlocks = { pageBlocks },
                        usedHeight = { usedHeight },
                        flushPage = ::flushPage,
                        appendBlock = { part, height ->
                            pageBlocks += part
                            usedHeight += height
                        },
                        reserveSpacing = { gap ->
                            if (gap > 0f && pageBlocks.isNotEmpty() && usedHeight + gap <= pageHeight) {
                                usedHeight += gap
                            } else if (gap > 0f && pageBlocks.isNotEmpty()) {
                                flushPage()
                            }
                        },
                    )
                }

                is NovelContentBlock.Illustration -> {
                    flushPage()
                    pages += NovelPageSlice(
                        index = pages.size,
                        blocks = listOf(NovelPageBlock.Illustration(block)),
                    )
                }
            }
        }
        flushPage()
        return pages
    }

    fun findPageIndexForPosition(
        pages: List<NovelPageSlice>,
        anchor: String,
        characterOffset: Int,
    ): Int {
        if (pages.isEmpty()) return 0
        val exact = pages.indexOfFirst { page ->
            page.blocks.any { block ->
                if (block.anchor != anchor) return@any false
                when (block) {
                    is NovelPageBlock.Paragraph -> characterOffset >= block.characterOffset &&
                        (characterOffset < block.endCharacterOffset ||
                            (characterOffset == block.endCharacterOffset && !block.continuesOnNextPage))
                    else -> true
                }
            }
        }
        if (exact >= 0) return exact

        val nearest = pages.indexOfLast { it.firstCharacterOffset <= characterOffset }
        return nearest.coerceAtLeast(0)
    }

    private fun appendParagraph(
        source: NovelContentBlock.Paragraph,
        layout: TextLayoutResult,
        pageHeightPx: Float,
        paragraphSpacingPx: Float,
        pageBlocks: () -> MutableList<NovelPageBlock>,
        usedHeight: () -> Float,
        flushPage: () -> Unit,
        appendBlock: (NovelPageBlock.Paragraph, Float) -> Unit,
        reserveSpacing: (Float) -> Unit,
    ) {
        val lineCount = layout.lineCount
        if (lineCount <= 0) return

        var firstLine = 0
        while (firstLine < lineCount) {
            if (pageBlocks().isNotEmpty() && usedHeight() >= pageHeightPx) flushPage()

            val available = (pageHeightPx - usedHeight()).coerceAtLeast(0f)
            var endLineExclusive = firstLine
            var chunkHeight = 0f
            while (endLineExclusive < lineCount) {
                val lineHeight = (layout.getLineBottom(endLineExclusive) - layout.getLineTop(endLineExclusive))
                    .coerceAtLeast(1f)
                val isFinalLine = endLineExclusive == lineCount - 1
                val trailingGap = if (isFinalLine) paragraphSpacingPx else 0f
                if (chunkHeight + lineHeight + trailingGap > available && endLineExclusive > firstLine) break
                if (chunkHeight + lineHeight + trailingGap > available && pageBlocks().isNotEmpty()) break
                chunkHeight += lineHeight
                endLineExclusive++
                // A single unusually tall line is allowed to overflow rather than loop forever.
                if (chunkHeight >= pageHeightPx && endLineExclusive == firstLine + 1) break
            }

            if (endLineExclusive == firstLine) {
                flushPage()
                continue
            }

            val start = layout.getLineStart(firstLine).coerceIn(0, source.text.length)
            val end = layout.getLineEnd(endLineExclusive - 1).coerceIn(start, source.text.length)
            val fragment = source.text.substring(start, end)
            val hasMore = endLineExclusive < lineCount
            val hasTrailingSpacing = !hasMore &&
                usedHeight() + chunkHeight + paragraphSpacingPx <= pageHeightPx
            appendBlock(
                NovelPageBlock.Paragraph(
                    source = source,
                    text = fragment,
                    characterOffset = source.characterOffset + start,
                    isParagraphStart = firstLine == 0,
                    continuesOnNextPage = hasMore,
                    hasTrailingSpacing = hasTrailingSpacing,
                ),
                chunkHeight,
            )
            firstLine = endLineExclusive
            if (hasMore) {
                flushPage()
            } else {
                reserveSpacing(paragraphSpacingPx)
            }
        }
    }

    private fun measure(
        text: String,
        style: TextStyle,
        widthPx: Int,
        textMeasurer: TextMeasurer,
    ): TextLayoutResult = textMeasurer.measure(
        text = AnnotatedString(text),
        style = style,
        constraints = Constraints(maxWidth = widthPx),
    )
}
