package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ReadingProgress(
    val contentId: ContentId,
    val updatedAtEpochMs: Long,
    val payload: ProgressPayload,
) {
    init {
        require(updatedAtEpochMs >= 0) { "Progress timestamp must not be negative." }
    }
}

@Serializable
sealed interface ProgressPayload {
    @Serializable
    data class Novel(
        val chapterId: ChapterId,
        val volumeId: VolumeId? = null,
        val contentAnchor: String,
        val characterOffset: Int = 0,
        val scrollPosition: Int = 0,
    ) : ProgressPayload {
        init {
            require(contentAnchor.isNotBlank()) { "Novel content anchor must not be blank." }
            require(characterOffset >= 0) { "Character offset must not be negative." }
            require(scrollPosition >= 0) { "Scroll position must not be negative." }
        }
    }

    @Serializable
    data class Manga(
        val chapterId: ChapterId,
        val pageId: String,
        val pageIndex: Int,
        val scrollOffset: Int = 0,
        /** Normalized fraction of the saved long-strip page already scrolled past. */
        val scrollOffsetFraction: Float = 0f,
        val zoom: Float = 1f,
    ) : ProgressPayload {
        init {
            require(pageId.isNotBlank()) { "Page ID must not be blank." }
            require(pageIndex >= 0) { "Page index must not be negative." }
            require(scrollOffset >= 0) { "Scroll offset must not be negative." }
            require(scrollOffsetFraction in 0f..1f) { "Scroll offset fraction must be between zero and one." }
            require(zoom.isFinite() && zoom > 0f) { "Zoom must be finite and positive." }
        }
    }

    @Serializable
    data class Anime(
        val seasonId: SeasonId,
        val episodeId: EpisodeId,
        val positionMs: Long,
        val durationMs: Long? = null,
        val completed: Boolean = false,
    ) : ProgressPayload {
        init {
            require(positionMs >= 0) { "Playback position must not be negative." }
            require(durationMs == null || durationMs > 0) { "Duration must be positive." }
            require(durationMs == null || positionMs <= durationMs) {
                "Playback position must not exceed duration."
            }
        }
    }
}
