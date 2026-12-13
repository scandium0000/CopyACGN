// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.media.online

import com.copyacgn.domain.playback.AnimePlaybackAttempt
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.playback.AnimePlaybackTarget
import com.copyacgn.domain.playback.AnimePlaybackCoordinator
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Short-lived Android handoff; the player Activity removes and closes its session on destroy. */
internal data class AnimePlaybackSession(
    val coordinator: AnimePlaybackCoordinator,
    val initialAttempt: AnimePlaybackAttempt,
    val title: String,
    val progressKey: String,
    val contentId: ContentId,
    val animeStructure: ContentStructure.Anime,
    val episodeTargets: List<AnimePlaybackTarget>,
    val initialTargetIndex: Int,
    val resolver: suspend (PlaybackRequest) -> PlaybackSource,
)

internal object AnimePlaybackSessionRegistry {
    private val sessions = ConcurrentHashMap<String, AnimePlaybackSession>()

    fun register(session: AnimePlaybackSession): String {
        val id = UUID.randomUUID().toString()
        sessions[id] = session
        return id
    }

    fun get(id: String): AnimePlaybackSession? = sessions[id]

    fun remove(id: String): AnimePlaybackSession? = sessions.remove(id)

    fun cancel(id: String) {
        remove(id)?.coordinator?.close()
    }
}
