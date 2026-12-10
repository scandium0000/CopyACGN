// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.ui.screens

import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.SeasonId
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
