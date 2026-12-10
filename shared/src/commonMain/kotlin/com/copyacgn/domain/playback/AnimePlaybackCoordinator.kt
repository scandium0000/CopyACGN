// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.domain.playback

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import kotlinx.coroutines.CancellationException

/** A concrete, provider-preserving request for the same episode on one line. */
data class AnimePlaybackCandidate(
    val contentId: ContentId,
    val line: EpisodeLine,
    val episode: Episode,
) {
    val request: PlaybackRequest
        get() = PlaybackRequest(
            contentId = contentId,
            episodeId = episode.id,
            lineId = line.id,
            providerPath = episode.providerPath,
        )
}

data class AnimePlaybackTarget(
    val line: EpisodeLine,
    val episode: Episode,
)

/** Plans playback without changing the provider's original line and episode ordering. */
object AnimePlaybackPlanner {
    fun defaultTarget(structure: ContentStructure.Anime): AnimePlaybackTarget? =
        structure.lines.firstNotNullOfOrNull { line ->
            val lineEpisodes = structure.episodes.filter { it.lineId == line.id }
            val episode = lineEpisodes.firstOrNull { it.number == 1 } ?: lineEpisodes.firstOrNull()
            episode?.let { AnimePlaybackTarget(line, it) }
        }

    fun candidates(
        structure: ContentStructure.Anime,
        contentId: ContentId,
        selected: AnimePlaybackTarget,
    ): List<AnimePlaybackCandidate> {
        val selectedLine = structure.lines.firstOrNull { it.id == selected.line.id } ?: selected.line
        val selectedIndex = structure.lines.indexOfFirst { it.id == selectedLine.id }
        val orderedLines = if (selectedIndex >= 0) {
            structure.lines.drop(selectedIndex) + structure.lines.take(selectedIndex)
        } else {
            listOf(selectedLine) + structure.lines
        }
        return orderedLines.mapNotNull { line ->
            matchingEpisode(structure, selected, line)?.let { episode ->
                AnimePlaybackCandidate(contentId, line, episode)
            }
        }.distinctBy { it.line.id }
    }

    private fun matchingEpisode(
        structure: ContentStructure.Anime,
        selected: AnimePlaybackTarget,
        line: EpisodeLine,
    ): Episode? {
        if (line.id == selected.line.id) return selected.episode
        val lineEpisodes = structure.episodes.filter { it.lineId == line.id }
        selected.episode.number?.let { number ->
            lineEpisodes.firstOrNull { it.number == number }?.let { return it }
        }
        lineEpisodes.firstOrNull {
            it.title.isNotBlank() && it.title == selected.episode.title
        }?.let { return it }
        if (selected.episode.number == null) {
            val selectedIndex = structure.episodes
                .filter { it.lineId == selected.line.id }
                .indexOfFirst { it.id == selected.episode.id }
            if (selectedIndex >= 0) return lineEpisodes.getOrNull(selectedIndex)
        }
        return null
    }
}

data class AnimePlaybackAttempt(
    val id: Long,
    val candidate: AnimePlaybackCandidate,
    val source: PlaybackSource,
)

sealed interface AnimePlaybackResolution {
    data class Ready(val attempt: AnimePlaybackAttempt) : AnimePlaybackResolution
    data class Exhausted(val attemptedLines: Int, val lastError: String?) : AnimePlaybackResolution
    data object Closed : AnimePlaybackResolution
    data object AlreadyPlaying : AnimePlaybackResolution
    data object AlreadyResolving : AnimePlaybackResolution
}

/**
 * Confined, sequential playback state machine shared by Compose and the Android player.
 *
 * A resolved source is only a candidate. It becomes terminal only after the native player
 * reports STATE_READY for the same attempt. Each line occurs at most once, and close()
 * invalidates every outstanding callback. Callers must not invoke resolveNextPlayable()
 * concurrently; AlreadyResolving makes an accidental overlapping request a harmless no-op.
 */
class AnimePlaybackCoordinator(
    private val candidates: List<AnimePlaybackCandidate>,
    private val resolver: suspend (PlaybackRequest) -> PlaybackSource,
) {
    enum class Phase { IDLE, RESOLVING, AWAITING_PLAYBACK, PLAYING, EXHAUSTED, CLOSED }

    var phase: Phase = Phase.IDLE
        private set
    var nextCandidateIndex: Int = 0
        private set
    var currentAttemptId: Long? = null
        private set
    var lastError: String? = null
        private set
    private var generation = 0L

    val candidateCount: Int get() = candidates.size

    suspend fun resolveNextPlayable(): AnimePlaybackResolution {
        if (phase == Phase.CLOSED) return AnimePlaybackResolution.Closed
        if (phase == Phase.PLAYING) return AnimePlaybackResolution.AlreadyPlaying
        if (phase == Phase.RESOLVING) return AnimePlaybackResolution.AlreadyResolving
        if (nextCandidateIndex >= candidates.size) {
            phase = Phase.EXHAUSTED
            return exhausted()
        }

        while (phase != Phase.CLOSED && nextCandidateIndex < candidates.size) {
            val candidate = candidates[nextCandidateIndex++]
            val attemptId = ++generation
            currentAttemptId = attemptId
            phase = Phase.RESOLVING
            val source = try {
                resolver(candidate.request)
            } catch (cancelled: CancellationException) {
                if (currentAttemptId == attemptId && phase == Phase.RESOLVING) {
                    currentAttemptId = null
                    phase = Phase.IDLE
                }
                throw cancelled
            } catch (failure: Throwable) {
                if (currentAttemptId == attemptId && phase == Phase.RESOLVING) {
                    lastError = failure.message ?: "播放源解析失败。"
                    currentAttemptId = null
                    phase = Phase.IDLE
                }
                null
            }
            if (phase == Phase.CLOSED) return AnimePlaybackResolution.Closed
            if (source == null || currentAttemptId != attemptId || phase != Phase.RESOLVING) continue
            phase = Phase.AWAITING_PLAYBACK
            return AnimePlaybackResolution.Ready(AnimePlaybackAttempt(attemptId, candidate, source))
        }
        if (phase == Phase.CLOSED) return AnimePlaybackResolution.Closed
        phase = Phase.EXHAUSTED
        currentAttemptId = null
        return exhausted()
    }

    /** Marks actual native media initialization as successful and stops all automatic fallback. */
    fun onPlaybackStarted(attemptId: Long): Boolean {
        if (phase != Phase.AWAITING_PLAYBACK || currentAttemptId != attemptId) return false
        phase = Phase.PLAYING
        return true
    }

    /** Accepts only a pre-READY failure from the current attempt; stale and post-start errors are ignored. */
    fun onPlaybackFailed(attemptId: Long, errorMessage: String? = null): Boolean {
        if (phase != Phase.AWAITING_PLAYBACK || currentAttemptId != attemptId) return false
        lastError = errorMessage?.takeIf(String::isNotBlank) ?: lastError
        currentAttemptId = null
        phase = Phase.IDLE
        return true
    }

    fun close() {
        generation++
        currentAttemptId = null
        phase = Phase.CLOSED
    }

    private fun exhausted(): AnimePlaybackResolution.Exhausted = AnimePlaybackResolution.Exhausted(
        attemptedLines = nextCandidateIndex,
        lastError = lastError,
    )
}
