package com.copyacgn.domain.model

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

@Serializable
@JvmInline
value class ChapterId(val value: String) {
    init {
        require(value.isNotBlank()) { "Chapter ID must not be blank." }
    }
}

@Serializable
@JvmInline
value class VolumeId(val value: String) {
    init {
        require(value.isNotBlank()) { "Volume ID must not be blank." }
    }
}

@Serializable
@JvmInline
value class SeasonId(val value: String) {
    init {
        require(value.isNotBlank()) { "Season ID must not be blank." }
    }
}

@Serializable
@JvmInline
value class EpisodeId(val value: String) {
    init {
        require(value.isNotBlank()) { "Episode ID must not be blank." }
    }
}

@Serializable
data class Volume(
    val id: VolumeId,
    val title: String,
    val number: Int? = null,
)

@Serializable
data class Chapter(
    val id: ChapterId,
    val title: String,
    val volumeId: VolumeId? = null,
    val number: Int? = null,
)

@Serializable
data class Season(
    val id: SeasonId,
    val title: String,
    val number: Int? = null,
    /** Original provider playlist/group key, retained for diagnostics and stable mapping. */
    val providerKey: String? = null,
)

/** Semantic name for a season-like record that represents an independent playback line. */
typealias EpisodeLine = Season
/** The identifier is shared with the legacy Season API. */
typealias EpisodeLineId = SeasonId

@Serializable
data class Episode(
    val id: EpisodeId,
    /** Legacy constructor/property name retained for source compatibility. */
    val seasonId: SeasonId,
    val title: String,
    val number: Int? = null,
    val durationMs: Long? = null,
    /** Exact same-site public episode-page path supplied by the provider. */
    val providerPath: String? = null,
) {
    /** Explicit domain-language alias: every episode belongs to one playback line. */
    val lineId: EpisodeLineId get() = seasonId
}

@Serializable
sealed interface ContentStructure {
    val chapters: List<Chapter>
        get() = emptyList()

    @Serializable
    data class Manga(
        val volumes: List<Volume> = emptyList(),
        override val chapters: List<Chapter>,
    ) : ContentStructure

    @Serializable
    data class LightNovel(
        val volumes: List<Volume> = emptyList(),
        override val chapters: List<Chapter>,
    ) : ContentStructure

    @Serializable
    data class Anime(
        /** Retained as `seasons` for serialized-data and source compatibility. */
        val seasons: List<Season>,
        val episodes: List<Episode>,
    ) : ContentStructure {
        val lines: List<EpisodeLine> get() = seasons
    }
}
