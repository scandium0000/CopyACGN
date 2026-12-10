package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class BrowseHistoryEntry(val summary: WorkSummary, val visitedAtEpochMs: Long) {
    init { require(visitedAtEpochMs >= 0L) }
}
