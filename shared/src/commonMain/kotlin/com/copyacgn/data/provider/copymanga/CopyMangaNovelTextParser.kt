package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.provider.ProviderException

/** Converts a bounded plain-text volume and its public section metadata into stable reader blocks. */
internal object CopyMangaNovelTextParser {
    private val numericReference = Regex("""&#(?:([0-9]+)|[xX]([0-9a-fA-F]+));""")

    fun parse(metadata: CopyNovelVolumeMetadata, rawText: String): NovelVolumeContent {
        val volumeId = VolumeId(metadata.volumeId)
        if (metadata.isLocked) {
            return NovelVolumeContent(
                volumeId = volumeId,
                title = metadata.volumeName,
                previousVolumeId = metadata.previousVolumeId?.let(::VolumeId),
                nextVolumeId = metadata.nextVolumeId?.let(::VolumeId),
                blocks = emptyList(),
                isLocked = true,
                sourceEncoding = metadata.encoding,
            )
        }
        if (rawText.isBlank()) invalid("轻小说正文为空。")
        if (rawText.length > MAX_TEXT_CHARS) invalid("轻小说正文超过当前安全解析上限。")

        val normalizedText = rawText.removePrefix("\uFEFF")
        val lines = normalizedText.split(Regex("\\r\\n|\\n|\\r"))
        val blocks = mutableListOf<NovelContentBlock>()
        var characterOffset = 0

        fun addParagraph(rawLine: String) {
            val clean = decodeNumericReferences(rawLine).trim()
            if (clean.isEmpty()) return
            val anchor = "${metadata.volumeId}:text:$characterOffset"
            blocks += NovelContentBlock.Paragraph(anchor, clean, characterOffset)
            characterOffset += clean.length + 1
        }

        if (metadata.entries.isEmpty()) {
            lines.forEach(::addParagraph)
        } else {
            metadata.entries.forEachIndexed { index, entry ->
                val heading = entry.name.trim()
                // Image entries use their name as an illustration caption, not as a
                // second standalone heading immediately before the same image.
                if (heading.isNotEmpty() && entry.contentType != 2) {
                    blocks += NovelContentBlock.Heading(
                        anchor = "${metadata.volumeId}:heading:$index",
                        title = decodeNumericReferences(heading),
                        sectionIndex = index,
                        characterOffset = characterOffset,
                    )
                }
                when (entry.contentType) {
                    1 -> {
                        val start = entry.startLine.coerceAtLeast(0)
                        val end = entry.endLine.coerceAtMost(lines.size)
                        if (start < end) for (lineIndex in start until end) addParagraph(lines[lineIndex])
                    }
                    2 -> {
                        val imageUrl = entry.imageUrl
                        if (imageUrl != null) {
                            blocks += NovelContentBlock.Illustration(
                                anchor = "${metadata.volumeId}:image:$index",
                                imageUrl = imageUrl,
                                caption = decodeNumericReferences(heading),
                                characterOffset = characterOffset,
                            )
                            characterOffset += 1
                        }
                    }
                }
            }
        }

        if (blocks.isEmpty()) invalid("轻小说正文没有可显示的文本或插图。")
        return NovelVolumeContent(
            volumeId = volumeId,
            title = metadata.volumeName,
            previousVolumeId = metadata.previousVolumeId?.let(::VolumeId),
            nextVolumeId = metadata.nextVolumeId?.let(::VolumeId),
            blocks = blocks,
            sourceEncoding = metadata.encoding,
        )
    }

    internal fun decodeNumericReferences(text: String): String {
        if (!text.contains("&#")) return text
        return numericReference.replace(text) { match ->
            val decimal = match.groupValues[1]
            val hexadecimal = match.groupValues[2]
            val codePoint = if (decimal.isNotEmpty()) decimal.toIntOrNull() else hexadecimal.toIntOrNull(16)
            if (codePoint == null || codePoint < 0x20 || codePoint in 0x7F..0x9F ||
                codePoint in 0xD800..0xDFFF || codePoint in 0x2028..0x2029 || codePoint > 0x10FFFF
            ) {
                match.value
            } else if (codePoint <= 0xFFFF) {
                codePoint.toChar().toString()
            } else {
                val scalar = codePoint - 0x10000
                val high = 0xD800 + (scalar shr 10)
                val low = 0xDC00 + (scalar and 0x3FF)
                charArrayOf(high.toChar(), low.toChar()).concatToString()
            }
        }
    }

    private fun invalid(message: String): Nothing = throw ProviderException(
        ProviderException.Reason.INVALID_DATA,
        message,
        allowEndpointFailover = false,
    )

    private const val MAX_TEXT_CHARS = 8_000_000
}
