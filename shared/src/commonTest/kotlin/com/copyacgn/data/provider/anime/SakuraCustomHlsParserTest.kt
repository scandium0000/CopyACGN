// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider.anime

import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.provider.ProviderException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFailsWith

class SakuraCustomHlsParserTest {
    @Test
    fun readsExplicitCustomHlsUrlFromPublicInlinePlayerConfiguration() {
        val html = """
            <html><body>
              <script>
                var player = { type: 'customHls', url: 'https://v.lzcdn31.com/20261006/12387_edf6/master.m3u8' };
              </script>
            </body></html>
        """.trimIndent()
        val source = DirectMediaSourceParser.parseHtml(
            html = html,
            baseUrl = "https://yinghuadongman.org.cn/v/71106-2-4/",
            referer = "https://yinghuadongman.org.cn/v/71106-2-4/",
            displayName = "樱花公开播放源",
        )
        assertEquals("https://v.lzcdn31.com/20261006/12387_edf6/master.m3u8", source.uri)
        assertEquals(PlaybackProtocol.HLS, source.protocol)
    }

    @Test
    fun customHlsDeclarationCanIdentifyAnExtensionlessPublicManifestUrl() {
        val source = DirectMediaSourceParser.fromDirectUri(
            rawUri = "https://v.lzcdn31.com/20261006/12387_edf6/manifest",
            baseUrl = "https://yinghuadongman.org.cn/v/71106-2-4/",
            referer = "https://yinghuadongman.org.cn/v/71106-2-4/",
            displayName = "樱花 customHls",
            declaredPlayerType = "customHls",
        )
        assertEquals(PlaybackProtocol.HLS, source.protocol)
    }

    @Test
    fun findsOnlyOneClearlyIdentifiedPublicPlayerFrame() {
        val html = """
            <html><body>
              <iframe id="video-player-frame" src="https://player.example/embed/123"></iframe>
            </body></html>
        """.trimIndent()
        assertEquals(
            "https://player.example/embed/123",
            DirectMediaSourceParser.findPublicPlayerFrame(html, "https://yinghuadongman.org.cn/v/1-1-1/"),
        )
        assertNull(DirectMediaSourceParser.findPublicPlayerFrame("<html><body></body></html>", "https://yinghuadongman.org.cn/v/1-1-1/"))
    }

    @Test
    fun rejectsNonPublicAndInsecureCdnAddressesEvenWhenMarkedCustomHls() {
        assertFailsWith<ProviderException> {
            DirectMediaSourceParser.fromDirectUri(
                rawUri = "http://cdn.example/video.m3u8",
                baseUrl = "https://yinghuadongman.org.cn/v/1-1-1/",
                referer = "https://yinghuadongman.org.cn/v/1-1-1/",
                displayName = "bad",
                declaredPlayerType = "customHls",
            )
        }
    }
}
