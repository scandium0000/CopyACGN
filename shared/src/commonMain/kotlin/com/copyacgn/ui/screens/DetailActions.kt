// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.ui.screens

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.playback.AnimePlaybackCoordinator
import com.copyacgn.domain.playback.AnimePlaybackPlanner
import com.copyacgn.domain.playback.AnimePlaybackTarget

/** Pure decisions keep content-type-specific detail actions testable without a Compose UI harness. */
internal fun detailCollectionLabel(type: ContentType, inLibrary: Boolean): String = when (type) {
    ContentType.ANIME -> if (inLibrary) "已收藏" else "加入收藏"
    ContentType.MANGA, ContentType.LIGHT_NOVEL -> if (inLibrary) "已加入书架" else "加入书架"
}

internal fun defaultAnimePlaybackTarget(structure: ContentStructure.Anime): AnimePlaybackTarget? =
    AnimePlaybackPlanner.defaultTarget(structure)

/**
 * Builds the exact selected-episode playback plan while the owning DetailRoute is still
 * active. Keeping this helper independent of navigation prevents a disposed detail screen
 * from clearing AppUiState.detail before the playback candidates have been constructed.
 */
internal fun createEpisodePlaybackCoordinator(
    structure: ContentStructure.Anime,
    contentId: ContentId,
    line: EpisodeLine,
    episode: Episode,
    resolver: suspend (PlaybackRequest) -> PlaybackSource,
): AnimePlaybackCoordinator? {
    val target = AnimePlaybackTarget(line, episode)
    val candidates = AnimePlaybackPlanner.candidates(structure, contentId, target)
    return candidates.takeIf { it.isNotEmpty() }?.let { AnimePlaybackCoordinator(it, resolver) }
}


/** Resolve last watched episode; after a completed episode, continue with its successor. */
internal fun resolveAnimeResumeTarget(
    structure: ContentStructure.Anime,
    progress: ReadingProgress?,
): AnimePlaybackTarget? {
    val saved = progress?.payload as? ProgressPayload.Anime
        ?: return AnimePlaybackPlanner.defaultTarget(structure)
    val line = structure.lines.firstOrNull { it.id == saved.seasonId }
        ?: return AnimePlaybackPlanner.defaultTarget(structure)
    val lineEpisodes = structure.episodes.filter { it.lineId == line.id }
    val savedIndex = lineEpisodes.indexOfFirst { it.id == saved.episodeId }
    if (savedIndex < 0) return AnimePlaybackPlanner.defaultTarget(structure)
    val target = if (saved.completed) lineEpisodes.getOrNull(savedIndex + 1) ?: lineEpisodes[savedIndex]
        else lineEpisodes[savedIndex]
    return AnimePlaybackTarget(line, target)
}
