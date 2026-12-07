package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class LibraryEntry(
    val contentId: ContentId,
    val addedAtEpochMs: Long,
    val pinned: Boolean = false,
    /** Lightweight metadata snapshot so the shelf does not depend on the active catalog page. */
    val summary: WorkSummary? = null,
) {
    init {
        require(addedAtEpochMs >= 0) { "Library timestamp must not be negative." }
    }
}
