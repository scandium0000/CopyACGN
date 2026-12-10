// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.ui.screens

import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.playback.AnimePlaybackPlanner
import com.copyacgn.domain.playback.AnimePlaybackTarget

/** Pure decisions keep content-type-specific detail actions testable without a Compose UI harness. */
internal fun detailCollectionLabel(type: ContentType, inLibrary: Boolean): String = when (type) {
    ContentType.ANIME -> if (inLibrary) "已收藏" else "加入收藏"
    ContentType.MANGA, ContentType.LIGHT_NOVEL -> if (inLibrary) "已加入书架" else "加入书架"
}

internal fun defaultAnimePlaybackTarget(structure: ContentStructure.Anime): AnimePlaybackTarget? =
    AnimePlaybackPlanner.defaultTarget(structure)
