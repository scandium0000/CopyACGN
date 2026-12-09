// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider.anime

import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.provider.ProviderException

/** Parsed, bounded source identity derived from the stable episode and line IDs. */
internal data class PlaybackEpisodeIdentity(
    val lineNumber: Int,
    val episodeNumber: Int,
)

/**
 * Verifies that a playback request belongs to this source/work and that the episode
 * and line IDs encode the same indices. No player URL or opaque token is accepted here.
 */
internal fun PlaybackRequest.requireEpisodeIdentity(
    sourceId: String,
    expectedWorkId: String,
): PlaybackEpisodeIdentity {
    val parts = episodeId.value.split(':')
    if (contentId.value != "$sourceId:anime:$expectedWorkId" ||
        parts.size != 4 ||
        parts[0] != sourceId ||
        parts[1] != expectedWorkId
    ) {
        throw ProviderException(
            ProviderException.Reason.NOT_FOUND,
            "分集请求与当前作品或数据源不匹配。",
            allowEndpointFailover = false,
        )
    }

    val lineNumber = parts[2].toIntOrNull()
    val episodeNumber = parts[3].toIntOrNull()
    if (lineNumber == null || lineNumber !in 1..64 ||
        episodeNumber == null || episodeNumber !in 1..5_000 ||
        lineId.value != "$sourceId:$expectedWorkId:$lineNumber"
    ) {
        throw ProviderException(
            ProviderException.Reason.INVALID_DATA,
            "分集或播放线路标识无效。",
            allowEndpointFailover = false,
        )
    }

    return PlaybackEpisodeIdentity(lineNumber, episodeNumber)
}
