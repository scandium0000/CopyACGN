package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class MangaReadMode {
    LONG_STRIP,
    PAGE_LEFT_TO_RIGHT,
    PAGE_RIGHT_TO_LEFT,
}

@Serializable
enum class NovelReadMode {
    SCROLL,
    PAGE_LEFT_TO_RIGHT,
    PAGE_RIGHT_TO_LEFT,
}

@Serializable
enum class ReaderPalette {
    SYSTEM,
    PAPER,
    WARM,
    DARK,
    BLACK,
}

/** Display preferences only. They never alter provider content or progress anchors. */
@Serializable
data class ReaderPreferences(
    val mangaReadMode: MangaReadMode = MangaReadMode.LONG_STRIP,
    val novelReadMode: NovelReadMode = NovelReadMode.PAGE_LEFT_TO_RIGHT,
    val novelFontSizeSp: Float = 18f,
    val novelLineHeightMultiplier: Float = 1.72f,
    val novelHorizontalPaddingDp: Float = 22f,
    val novelVerticalPaddingDp: Float = 18f,
    val novelParagraphSpacingDp: Float = 12f,
    val palette: ReaderPalette = ReaderPalette.SYSTEM,
    val useSerifFont: Boolean = false,
    val convertTraditionalToSimplified: Boolean = false,
) {
    init {
        require(novelFontSizeSp in 12f..36f)
        require(novelLineHeightMultiplier in 1.2f..2.5f)
        require(novelHorizontalPaddingDp in 8f..48f)
        require(novelVerticalPaddingDp in 4f..40f)
        require(novelParagraphSpacingDp in 0f..32f)
    }
}
