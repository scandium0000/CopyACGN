package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class LibraryEntry(
    val contentId: ContentId,
    val addedAtEpochMs: Long,
    val pinned: Boolean = false,
) {
    init {
        require(addedAtEpochMs >= 0) { "Library timestamp must not be negative." }
    }
}
