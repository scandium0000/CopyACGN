package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

enum class ContentType {
    MANGA,
    LIGHT_NOVEL,
    ANIME,
}

enum class ContentOrigin {
    REMOTE,
    LOCAL,
}

enum class WorkStatus {
    ONGOING,
    COMPLETED,
    HIATUS,
    UNKNOWN,
}

@Serializable
data class WorkSummary(
    val id: ContentId,
    val type: ContentType,
    val origin: ContentOrigin = ContentOrigin.REMOTE,
    val title: String,
    val authors: List<String> = emptyList(),
    val coverUrl: String? = null,
) {
    init {
        require(title.isNotBlank()) { "Work title must not be blank." }
    }
}

@Serializable
data class WorkDetail(
    val summary: WorkSummary,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val status: WorkStatus = WorkStatus.UNKNOWN,
    val structure: ContentStructure,
) {
    init {
        val matches = when (summary.type) {
            ContentType.MANGA -> structure is ContentStructure.Manga
            ContentType.LIGHT_NOVEL -> structure is ContentStructure.LightNovel
            ContentType.ANIME -> structure is ContentStructure.Anime
        }
        require(matches) { "Content structure must match the work type." }
    }
}

@Serializable
data class ContentCollection(
    val id: String,
    val title: String,
    val workIds: List<ContentId>,
) {
    init {
        require(id.isNotBlank()) { "Collection ID must not be blank." }
        require(title.isNotBlank()) { "Collection title must not be blank." }
    }
}
