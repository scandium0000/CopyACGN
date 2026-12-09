// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider.anime

import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.provider.ProviderException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DirectMediaSourceParserTest {
    @Test
    fun resolvesPublicHtml5HlsAndRelativeUris() {
        val source = DirectMediaSourceParser.parseHtml(
            html = """<html><body><video><source src="master.m3u8?token=sample" type="application/vnd.apple.mpegurl"></video></body></html>""",
            baseUrl = "https://player.example/vod/play/1/1/1.html",
            referer = "https://player.example/vod/play/1/1/1.html",
            displayName = "测试线路",
        )

        assertEquals("https://player.example/vod/play/1/1/master.m3u8?token=sample", source.uri)
        assertEquals(PlaybackProtocol.HLS, source.protocol)
        assertEquals("https://player.example/vod/play/1/1/1.html", source.requestHeaders["Referer"])
    }

    @Test
    fun classifiesDashAndProgressiveMediaExplicitly() {
        val dash = DirectMediaSourceParser.fromDirectUri(
            "https://cdn.example/manifest.mpd",
            "https://source.example/",
            "https://source.example/watch/1",
            "DASH",
        )
        val mp4 = DirectMediaSourceParser.fromDirectUri(
            "https://cdn.example/video.mp4",
            "https://source.example/",
            "https://source.example/watch/1",
            "MP4",
        )

        assertEquals(PlaybackProtocol.DASH, dash.protocol)
        assertEquals(PlaybackProtocol.PROGRESSIVE, mp4.protocol)
    }

    @Test
    fun refusesIframeOnlyPagesOpaqueSchemesAndStandaloneM4sSegments() {
        assertFailsWith<ProviderException> {
            DirectMediaSourceParser.parseHtml(
                """<html><body><iframe src="https://embed.example/player"></iframe></body></html>""",
                "https://source.example/watch/1",
                "https://source.example/watch/1",
                "测试线路",
            )
        }
        assertFailsWith<ProviderException> {
            DirectMediaSourceParser.fromDirectUri(
                "blob:https://source.example/id",
                "https://source.example/",
                "https://source.example/",
                "测试线路",
            )
        }
        assertFailsWith<ProviderException> {
            DirectMediaSourceParser.fromDirectUri(
                "https://cdn.example/chunk-001.m4s",
                "https://source.example/",
                "https://source.example/",
                "测试线路",
            )
        }
    }

    @Test
    fun refusesInsecureAndPrivateNetworkMediaUrls() {
        assertFailsWith<ProviderException> {
            DirectMediaSourceParser.fromDirectUri(
                "http://cdn.example/video.mp4",
                "https://source.example/",
                "https://source.example/",
                "测试线路",
            )
        }
        assertFailsWith<ProviderException> {
            DirectMediaSourceParser.fromDirectUri(
                "https://127.0.0.1/video.mp4",
                "https://source.example/",
                "https://source.example/",
                "测试线路",
            )
        }
    }
}
