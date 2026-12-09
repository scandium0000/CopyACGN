// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlaybackContractTest {
    @Test
    fun playbackRequestKeepsWorkEpisodeAndLineIdentity() {
        val request = PlaybackRequest(
            contentId = ContentId("yinghua:anime:71106"),
            episodeId = EpisodeId("yinghua:71106:2:4"),
            lineId = SeasonId("yinghua:71106:2"),
        )

        assertEquals("yinghua:anime:71106", request.contentId.value)
        assertEquals("yinghua:71106:2:4", request.episodeId.value)
        assertEquals("yinghua:71106:2", request.lineId.value)
    }

    @Test
    fun playbackSourceAcceptsHlsAndDashesAsExplicitProtocols() {
        val hls = PlaybackSource(
            uri = "https://media.example/master.m3u8",
            protocol = PlaybackProtocol.HLS,
            displayName = "主线路",
            requestHeaders = mapOf("Referer" to "https://source.example/"),
        )
        val dash = PlaybackSource(
            uri = "https://media.example/manifest.mpd",
            protocol = PlaybackProtocol.DASH,
            displayName = "备用线路",
        )

        assertEquals(PlaybackProtocol.HLS, hls.protocol)
        assertEquals(PlaybackProtocol.DASH, dash.protocol)
    }

    @Test
    fun rejectsNonHttpMediaUrisAndUnsafeHeaderValues() {
        assertFailsWith<IllegalArgumentException> {
            PlaybackSource("file:///private/video.mp4", PlaybackProtocol.PROGRESSIVE, "本地文件")
        }
        assertFailsWith<IllegalArgumentException> {
            PlaybackSource(
                "https://media.example/video.m3u8",
                PlaybackProtocol.HLS,
                "线路",
                requestHeaders = mapOf("Referer" to "https://source.example/\r\nX-Injected: yes"),
            )
        }
    }

    @Test
    fun subtitleTracksRequireAbsoluteHttpUris() {
        assertFailsWith<IllegalArgumentException> {
            PlaybackSubtitleTrack(uri = "//cdn.example/subtitle.vtt")
        }
        assertEquals(
            "https://cdn.example/subtitle.vtt",
            PlaybackSubtitleTrack(uri = "https://cdn.example/subtitle.vtt", language = "zh-CN").uri,
        )
    }
}
