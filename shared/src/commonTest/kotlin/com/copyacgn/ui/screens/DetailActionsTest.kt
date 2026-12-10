// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.ui.screens

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.playback.AnimePlaybackResolution
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.SeasonId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class DetailActionsTest {
    @Test
    fun animeUsesCollectionLabelsWithoutChangingBookshelfLabels() {
        assertEquals("加入收藏", detailCollectionLabel(ContentType.ANIME, inLibrary = false))
        assertEquals("已收藏", detailCollectionLabel(ContentType.ANIME, inLibrary = true))
        assertEquals("加入书架", detailCollectionLabel(ContentType.MANGA, inLibrary = false))
        assertEquals("已加入书架", detailCollectionLabel(ContentType.MANGA, inLibrary = true))
        assertEquals("加入书架", detailCollectionLabel(ContentType.LIGHT_NOVEL, inLibrary = false))
        assertEquals("已加入书架", detailCollectionLabel(ContentType.LIGHT_NOVEL, inLibrary = true))
    }

    @Test
    fun defaultAnimeActionUsesOriginalFirstLineAndItsFirstEpisode() {
        val first = EpisodeLine(SeasonId("line-1"), "第一线路")
        val second = EpisodeLine(SeasonId("line-2"), "第二线路")
        val target = defaultAnimePlaybackTarget(
            ContentStructure.Anime(
                seasons = listOf(first, second),
                episodes = listOf(
                    Episode(EpisodeId("1-2"), first.id, "第 2 集", number = 2),
                    Episode(EpisodeId("2-1"), second.id, "第 1 集", number = 1),
                    Episode(EpisodeId("1-1"), first.id, "第 1 集", number = 1, providerPath = "/v/1-1-1"),
                ),
            ),
        )
        assertEquals(first.id, target?.line?.id)
        assertEquals(EpisodeId("1-1"), target?.episode?.id)
        assertEquals("/v/1-1-1", target?.episode?.providerPath)
    }

    @Test
    fun animeWithoutPlayableEpisodesHasNoTarget() {
        val structure = ContentStructure.Anime(
            seasons = listOf(EpisodeLine(SeasonId("empty"), "空线路")),
            episodes = emptyList(),
        )
        assertNull(defaultAnimePlaybackTarget(structure))
    }

    @Test
    fun episodePlaybackCoordinatorUsesTheSelectedDetailSnapshot() = runTest {
        val firstLine = EpisodeLine(SeasonId("yinghua:71106:1"), "线路 1", 1)
        val secondLine = EpisodeLine(SeasonId("yinghua:71106:2"), "线路 2", 2)
        val firstEpisode = Episode(
            id = EpisodeId("yinghua:71106:1:4"),
            seasonId = firstLine.id,
            title = "第 4 集",
            number = 4,
            providerPath = "/v/71106-1-4",
        )
        val selectedEpisode = Episode(
            id = EpisodeId("yinghua:71106:2:4"),
            seasonId = secondLine.id,
            title = "第 4 集",
            number = 4,
            providerPath = "/v/71106-2-4",
        )
        val structure = ContentStructure.Anime(
            seasons = listOf(firstLine, secondLine),
            episodes = listOf(firstEpisode, selectedEpisode),
        )
        var requestedPath: String? = null
        val coordinator = createEpisodePlaybackCoordinator(
            structure = structure,
            contentId = ContentId("yinghua:anime:71106"),
            line = secondLine,
            episode = selectedEpisode,
        ) { request ->
            requestedPath = request.providerPath
            PlaybackSource(
                uri = "https://media.example/71106-line-2-episode-4.m3u8",
                protocol = PlaybackProtocol.HLS,
                displayName = "Mock Sakura HLS",
            )
        }

        val activeCoordinator = requireNotNull(coordinator) {
            "A selected detail episode must produce at least one candidate"
        }
        assertEquals(2, activeCoordinator.candidateCount, "The selected line should be tried first, then its fallback")
        val ready = assertIs<AnimePlaybackResolution.Ready>(activeCoordinator.resolveNextPlayable())
        assertEquals(secondLine.id, ready.attempt.candidate.line.id)
        assertEquals(selectedEpisode.id, ready.attempt.candidate.episode.id)
        assertEquals("/v/71106-2-4", requestedPath)
    }

}
