// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.ui.screens

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.SeasonId
import kotlin.test.Test
import kotlin.test.assertEquals

class AnimeResumeTargetTest {
    private val line = EpisodeLine(SeasonId("r11-line"), "默认线路")
    private val structure = ContentStructure.Anime(
        seasons = listOf(line),
        episodes = (1..10).map { number ->
            Episode(EpisodeId("r11-episode-$number"), line.id, "第 $number 集", number)
        },
    )

    @Test
    fun resumesTheSavedEpisodeInsteadOfStartingFromEpisodeOne() {
        val target = resolveAnimeResumeTarget(structure, progress(8, completed = false))
        assertEquals(EpisodeId("r11-episode-8"), target?.episode?.id)
    }

    @Test
    fun completedEpisodeContinuesWithItsSuccessor() {
        val target = resolveAnimeResumeTarget(structure, progress(8, completed = true))
        assertEquals(EpisodeId("r11-episode-9"), target?.episode?.id)
    }

    @Test
    fun completedFinalEpisodeStaysOnTheFinalEpisode() {
        val target = resolveAnimeResumeTarget(structure, progress(10, completed = true))
        assertEquals(EpisodeId("r11-episode-10"), target?.episode?.id)
    }

    @Test
    fun staleLineRecordFallsBackToTheDefaultTarget() {
        val stale = ReadingProgress(
            contentId = ContentId("r11-anime"),
            updatedAtEpochMs = 10L,
            payload = ProgressPayload.Anime(SeasonId("removed-line"), EpisodeId("removed-episode"), 60_000L),
        )
        val target = resolveAnimeResumeTarget(structure, stale)
        assertEquals(EpisodeId("r11-episode-1"), target?.episode?.id)
    }

    private fun progress(number: Int, completed: Boolean) = ReadingProgress(
        contentId = ContentId("r11-anime"),
        updatedAtEpochMs = 10L,
        payload = ProgressPayload.Anime(
            seasonId = line.id,
            episodeId = EpisodeId("r11-episode-$number"),
            positionMs = if (completed) 1_000_000L else 480_000L,
            durationMs = 1_000_000L,
            completed = completed,
        ),
    )
}
