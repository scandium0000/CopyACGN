// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.domain.playback

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.model.SeasonId
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AnimePlaybackCoordinatorTest {
    private val contentId = ContentId("yinghua:anime:7")
    private val lines = listOf(line(1), line(2), line(3))
    private val structure = ContentStructure.Anime(
        seasons = lines,
        episodes = lines.flatMap { line -> listOf(episode(line, 1), episode(line, 2)) },
    )

    @Test
    fun firstSuccessfulResolutionUsesFirstLine() = runTest {
        val requests = mutableListOf<String>()
        val coordinator = coordinator { request ->
            requests += request.lineId.value
            source(request.lineId.value)
        }
        val ready = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        assertEquals(listOf(lines.first().id.value), requests)
        assertEquals(lines.first().id, ready.attempt.candidate.line.id)
        assertEquals(1, coordinator.nextCandidateIndex)
    }

    @Test
    fun resolutionFailuresContinueThroughSecondAndThirdLines() = runTest {
        val requests = mutableListOf<String>()
        val coordinator = coordinator { request ->
            requests += request.lineId.value
            if (!request.lineId.value.endsWith(":3")) error("unavailable")
            source(request.lineId.value)
        }
        val ready = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        assertEquals(lines.map { it.id.value }, requests)
        assertEquals(lines[2].id, ready.attempt.candidate.line.id)
    }

    @Test
    fun resolvedSourceThatFailsBeforeNativeReadyFallsBack() = runTest {
        val requests = mutableListOf<String>()
        val coordinator = coordinator { request ->
            requests += request.lineId.value
            source(request.lineId.value)
        }
        val first = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        assertTrue(coordinator.onPlaybackFailed(first.attempt.id))
        val second = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        assertEquals(lines.map { it.id.value }.take(2), requests)
        assertEquals(lines[1].id, second.attempt.candidate.line.id)
    }

    @Test
    fun nativeReadyStopsFallbackAndRejectsLaterFailureCallbacks() = runTest {
        val coordinator = coordinator { source(it.lineId.value) }
        val ready = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        assertTrue(coordinator.onPlaybackStarted(ready.attempt.id))
        assertFalse(coordinator.onPlaybackFailed(ready.attempt.id))
        assertEquals(AnimePlaybackCoordinator.Phase.PLAYING, coordinator.phase)
        assertEquals(AnimePlaybackResolution.AlreadyPlaying, coordinator.resolveNextPlayable())
        assertEquals(1, coordinator.nextCandidateIndex)
    }

    @Test
    fun allFailuresEndWithoutRepeatingAnyLine() = runTest {
        val requests = mutableListOf<String>()
        val coordinator = coordinator { request ->
            requests += request.lineId.value
            error("failed ${request.lineId.value}")
        }
        val exhausted = assertIs<AnimePlaybackResolution.Exhausted>(coordinator.resolveNextPlayable())
        assertEquals(lines.map { it.id.value }, requests)
        assertEquals(3, exhausted.attemptedLines)
        assertEquals(AnimePlaybackCoordinator.Phase.EXHAUSTED, coordinator.phase)
        assertIs<AnimePlaybackResolution.Exhausted>(coordinator.resolveNextPlayable())
        assertEquals(3, requests.size)
    }

    @Test
    fun staleCallbacksCannotCompleteOrFailANewerAttempt() = runTest {
        val coordinator = coordinator { source(it.lineId.value) }
        val first = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        assertTrue(coordinator.onPlaybackFailed(first.attempt.id))
        val second = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        assertFalse(coordinator.onPlaybackStarted(first.attempt.id))
        assertFalse(coordinator.onPlaybackFailed(first.attempt.id))
        assertEquals(AnimePlaybackCoordinator.Phase.AWAITING_PLAYBACK, coordinator.phase)
        assertTrue(coordinator.onPlaybackStarted(second.attempt.id))
    }

    @Test
    fun closeInvalidatesDelayedResolutionAndPlaybackEvents() = runTest {
        val coordinator = coordinator { source(it.lineId.value) }
        val ready = assertIs<AnimePlaybackResolution.Ready>(coordinator.resolveNextPlayable())
        coordinator.close()
        assertFalse(coordinator.onPlaybackStarted(ready.attempt.id))
        assertFalse(coordinator.onPlaybackFailed(ready.attempt.id))
        assertEquals(AnimePlaybackResolution.Closed, coordinator.resolveNextPlayable())
        assertEquals(1, coordinator.nextCandidateIndex)
    }

    @Test
    fun closeWhileResolverIsInFlightDiscardsItsDelayedResult() = runTest {
        val resolverStarted = CompletableDeferred<Unit>()
        val resolverResult = CompletableDeferred<PlaybackSource>()
        val coordinator = coordinator { request ->
            resolverStarted.complete(Unit)
            resolverResult.await()
        }
        val resolving = async { coordinator.resolveNextPlayable() }
        resolverStarted.await()
        coordinator.close()
        resolverResult.complete(source("late"))
        assertEquals(AnimePlaybackResolution.Closed, resolving.await())
        assertEquals(AnimePlaybackCoordinator.Phase.CLOSED, coordinator.phase)
        assertEquals(1, coordinator.nextCandidateIndex)
    }

    @Test
    fun plannerMatchesEpisodeNumberAndStartsWithSelectedLine() {
        val selected = AnimePlaybackTarget(lines[1], episode(lines[1], 2))
        val candidates = AnimePlaybackPlanner.candidates(structure, contentId, selected)
        assertEquals(listOf(lines[1].id, lines[2].id, lines[0].id), candidates.map { it.line.id })
        assertTrue(candidates.all { it.episode.number == 2 })
        assertEquals("/v/7-2-2", candidates.first().request.providerPath)
    }

    private fun coordinator(resolver: suspend (com.copyacgn.domain.model.PlaybackRequest) -> PlaybackSource) =
        AnimePlaybackCoordinator(
            AnimePlaybackPlanner.candidates(
                structure,
                contentId,
                AnimePlaybackTarget(lines.first(), episode(lines.first(), 1)),
            ),
            resolver,
        )

    private fun source(suffix: String) = PlaybackSource(
        uri = "https://media.example/$suffix.m3u8",
        protocol = PlaybackProtocol.HLS,
        displayName = suffix,
    )

    private companion object {
        fun line(number: Int) = EpisodeLine(SeasonId("yinghua:7:$number"), "线路 $number", number)
        fun episode(line: EpisodeLine, number: Int): Episode {
            val lineNumber = line.id.value.substringAfterLast(':')
            return Episode(
                id = EpisodeId("yinghua:7:$lineNumber:$number"),
                seasonId = line.id,
                title = "第 $number 集",
                number = number,
                providerPath = "/v/7-$lineNumber-$number",
            )
        }
    }
}
