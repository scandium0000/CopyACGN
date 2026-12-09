// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider.anime

import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.provider.ProviderException
import com.fleeksoft.ksoup.Ksoup
import io.ktor.http.Url

/**
 * Accepts only a media URL explicitly exposed by a public HTML5 video/source element
 * or a metadata field. It does not inspect player scripts, follow iframe players,
 * decode opaque values, or bypass account/DRM/access controls.
 */
internal object DirectMediaSourceParser {
    fun parseHtml(
        html: String,
        baseUrl: String,
        referer: String,
        displayName: String,
    ): PlaybackSource {
        if (html.isBlank() || html.length > MAX_HTML_CHARS) {
            invalid("播放页面为空或超过当前解析上限。")
        }

        val document = try {
            Ksoup.parse(html = html, baseUri = baseUrl)
        } catch (failure: Throwable) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "播放页面 HTML 无法解析。",
                failure,
                allowEndpointFailover = false,
            )
        }

        val candidates = document.select("video source[src], video[src]")
            .mapNotNull { element ->
                element.attr("src").trim().takeIf(String::isNotBlank)
                    ?.let { raw -> raw to element.attr("type").trim().takeIf(String::isNotBlank) }
            }

        if (candidates.isEmpty()) {
            val reason = if (document.selectFirst("iframe[src]") != null) {
                "此线路只提供嵌入式播放器，没有公开声明可直接播放的媒体地址。"
            } else {
                "播放页面没有公开声明 HTML5 video/source 媒体地址。"
            }
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                reason,
                allowEndpointFailover = false,
            )
        }

        var lastFailure: ProviderException? = null
        for ((rawUri, mimeType) in candidates) {
            try {
                return fromDirectUri(
                    rawUri = rawUri,
                    baseUrl = baseUrl,
                    referer = referer,
                    displayName = displayName,
                    declaredMimeType = mimeType,
                )
            } catch (failure: ProviderException) {
                lastFailure = failure
            }
        }
        throw lastFailure ?: ProviderException(
            ProviderException.Reason.INVALID_DATA,
            "播放页面没有可用的直接媒体地址。",
            allowEndpointFailover = false,
        )
    }

    fun fromDirectUri(
        rawUri: String,
        baseUrl: String,
        referer: String,
        displayName: String,
        declaredMimeType: String? = null,
    ): PlaybackSource {
        val uri = normalizePublicHttpsUrl(rawUri, baseUrl)
        val parsed = parseUrl(uri)
        val extension = parsed.encodedPath.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        val mime = declaredMimeType?.lowercase()

        val protocol = when {
            extension == "m4s" -> unsupported("检测到独立 m4s 分段。它不是完整播放清单，不能单独作为视频源。")
            extension == "m3u8" || mime?.contains("mpegurl") == true -> PlaybackProtocol.HLS
            extension == "mpd" || mime?.contains("dash+xml") == true -> PlaybackProtocol.DASH
            extension in PROGRESSIVE_EXTENSIONS || mime?.startsWith("video/") == true ->
                PlaybackProtocol.PROGRESSIVE
            else -> unsupported("源站返回的地址没有可识别的 HLS、DASH 或渐进式媒体类型。")
        }

        val safeReferer = normalizePublicHttpsUrl(referer, baseUrl)
        val outputMime = when (protocol) {
            PlaybackProtocol.HLS -> declaredMimeType ?: "application/vnd.apple.mpegurl"
            PlaybackProtocol.DASH -> declaredMimeType ?: "application/dash+xml"
            PlaybackProtocol.PROGRESSIVE -> declaredMimeType
            PlaybackProtocol.UNKNOWN -> null
        }

        return PlaybackSource(
            uri = uri,
            protocol = protocol,
            displayName = displayName.take(160).ifBlank { "公开媒体资源" },
            mimeType = outputMime,
            requestHeaders = mapOf("Referer" to safeReferer),
        )
    }

    private fun normalizePublicHttpsUrl(raw: String, baseUrl: String): String {
        val value = raw.trim()
        if (value.isEmpty() || value.length > MAX_URL_CHARS ||
            value.any { it.isWhitespace() || it.code < 0x20 }
        ) {
            invalid("媒体地址为空、过长或包含非法字符。")
        }

        val base = parseUrl(baseUrl)
        val origin = buildString {
            append("https://")
            append(base.host)
            if (base.port != 443) append(':').append(base.port)
        }
        val basePath = base.encodedPath
        val directory = if (basePath.endsWith('/')) {
            basePath
        } else {
            val parent = basePath.substringBeforeLast('/', "")
            if (parent.isBlank()) "/" else "$parent/"
        }

        val absolute = when {
            value.startsWith("https://", ignoreCase = true) -> value
            value.startsWith("http://", ignoreCase = true) ->
                unsupported("源站仅提供 HTTP 媒体地址；为避免明文传输，本阶段不接入。")
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> origin + value
            else -> origin + directory + value
        }
        val parsed = parseUrl(absolute)
        val host = parsed.host.lowercase().trimEnd('.')
        val looksLikeIp = host.contains(':') || host.matches(Regex("^[0-9.]+$"))
        val forbiddenHost = host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") || host.endsWith(".internal") ||
            host.endsWith(".lan") || host.endsWith(".home")

        if (parsed.protocol.name != "https" || host.isBlank() || !host.contains('.') ||
            looksLikeIp || forbiddenHost || parsed.port != 443 ||
            !parsed.user.isNullOrEmpty() || !parsed.password.isNullOrEmpty() ||
            parsed.fragment.isNotEmpty()
        ) {
            invalid("媒体地址不是允许的公开 HTTPS 地址。")
        }
        return parsed.toString()
    }

    private fun parseUrl(value: String): Url = try {
        Url(value)
    } catch (failure: Throwable) {
        throw ProviderException(
            ProviderException.Reason.INVALID_DATA,
            "媒体地址不是有效 URL。",
            failure,
            allowEndpointFailover = false,
        )
    }

    private fun invalid(message: String): Nothing = throw ProviderException(
        ProviderException.Reason.INVALID_DATA,
        message,
        allowEndpointFailover = false,
    )

    private fun unsupported(message: String): Nothing = throw ProviderException(
        ProviderException.Reason.UNSUPPORTED_CAPABILITY,
        message,
        allowEndpointFailover = false,
    )

    private const val MAX_HTML_CHARS = 1_500_000
    private const val MAX_URL_CHARS = 8_192
    private val PROGRESSIVE_EXTENSIONS = setOf("mp4", "m4v", "mov", "webm", "mkv", "ts")
}
