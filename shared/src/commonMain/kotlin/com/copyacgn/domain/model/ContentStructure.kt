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
)

@Serializable
data class Episode(
    val id: EpisodeId,
    val seasonId: SeasonId,
    val title: String,
    val number: Int? = null,
    val durationMs: Long? = null,
)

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
        val seasons: List<Season>,
        val episodes: List<Episode>,
    ) : ContentStructure
}
