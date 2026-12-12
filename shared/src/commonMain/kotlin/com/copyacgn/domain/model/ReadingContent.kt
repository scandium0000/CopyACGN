package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

/** A single, ordered image page in a manga chapter. */
@Serializable
data class MangaPage(
    /** Stable within one chapter; suitable for restoring reading progress. */
    val id: String,
    val index: Int,
    val imageUrl: String,
) {
    init {
        require(id.isNotBlank()) { "Manga page ID must not be blank." }
        require(index >= 0) { "Manga page index must not be negative." }
        require(isSupportedReadingImageUri(imageUrl)) { "Manga pages must use HTTPS or an app-controlled content URI." }
    }
}

@Serializable
data class MangaChapterContent(
    val chapterId: ChapterId,
    val title: String,
    val previousChapterId: ChapterId? = null,
    val nextChapterId: ChapterId? = null,
    val isLongStrip: Boolean = false,
    val pages: List<MangaPage>,
) {
    init {
        require(title.isNotBlank()) { "Manga chapter title must not be blank." }
        require(pages.isNotEmpty()) { "A readable manga chapter must contain pages." }
        require(pages.map { it.id }.distinct().size == pages.size) { "Manga page IDs must be unique." }
        require(pages.map { it.index } == pages.indices.toList()) { "Manga page indices must be contiguous and ordered." }
    }
}

/** Stable, display-independent blocks for light-novel content. */
@Serializable
sealed interface NovelContentBlock {
    val anchor: String
    val characterOffset: Int

    @Serializable
    data class Heading(
        override val anchor: String,
        val title: String,
        val sectionIndex: Int,
        override val characterOffset: Int,
    ) : NovelContentBlock

    @Serializable
    data class Paragraph(
        override val anchor: String,
        val text: String,
        override val characterOffset: Int,
    ) : NovelContentBlock

    @Serializable
    data class Illustration(
        override val anchor: String,
        val imageUrl: String,
        val caption: String = "",
        override val characterOffset: Int,
    ) : NovelContentBlock
}

@Serializable
data class NovelVolumeContent(
    val volumeId: VolumeId,
    val title: String,
    val previousVolumeId: VolumeId? = null,
    val nextVolumeId: VolumeId? = null,
    val blocks: List<NovelContentBlock> = emptyList(),
    val isLocked: Boolean = false,
    val sourceEncoding: String = "UTF-8",
) {
    init {
        require(title.isNotBlank()) { "Novel volume title must not be blank." }
        require(blocks.map { it.anchor }.distinct().size == blocks.size) { "Novel block anchors must be unique." }
        require(blocks.all { it.anchor.isNotBlank() && it.characterOffset >= 0 }) {
            "Novel blocks require stable anchors and non-negative character offsets."
        }
        require(blocks.filterIsInstance<NovelContentBlock.Illustration>().all { isSupportedReadingImageUri(it.imageUrl) }) {
            "Novel illustrations must use HTTPS or an app-controlled content URI."
        }
        require(!isLocked || blocks.isEmpty()) { "Locked novel volumes must not expose content blocks." }
    }
}


/**
 * Shared reader models accept network HTTPS images and only this app's FileProvider content URIs.
 * File paths and arbitrary content providers are intentionally rejected.
 */
private fun isSupportedReadingImageUri(value: String): Boolean {
    if (value.startsWith("https://", ignoreCase = true)) return true
    if (!value.startsWith("content://", ignoreCase = true)) return false
    val authority = value.removePrefix("content://").substringBefore('/')
    return authority.equals("com.copyacgn.downloadfiles", ignoreCase = true) &&
        !value.contains('\\')
}
