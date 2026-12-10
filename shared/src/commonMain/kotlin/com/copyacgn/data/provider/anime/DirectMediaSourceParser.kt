// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider.anime

import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.provider.ProviderException
import com.fleeksoft.ksoup.Ksoup
import io.ktor.http.Url

/**
 * Reads only media URLs explicitly published in a public player page: HTML5 video/source
 * elements, player data attributes, or plain-text URL fields in an inline player config.
 * It never evaluates JavaScript, decodes opaque tokens, traverses nested frames, or bypasses
 * authentication, DRM, or access controls.
 */
internal object DirectMediaSourceParser {
    private data class Candidate(val uri: String, val mimeType: String? = null, val playerType: String? = null)

    fun parseHtml(
        html: String,
        baseUrl: String,
        referer: String,
        displayName: String,
    ): PlaybackSource {
        if (html.isBlank() || html.length > MAX_HTML_CHARS) invalid("播放页面为空或超过当前解析上限。")
        val document = try {
            Ksoup.parse(html = html, baseUri = baseUrl)
        } catch (failure: Throwable) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "播放页面 HTML 无法解析。", failure, allowEndpointFailover = false)
        }

        val candidates = mutableListOf<Candidate>()
        document.select("video source[src], video[src], source[src]").forEach { element ->
            val uri = element.attr("src").trim()
            if (uri.isNotEmpty()) {
                val mime = element.attr("type").trim().ifBlank { null }
                candidates += Candidate(uri, mimeType = mime)
            }
        }
        document.select("meta[property=og:video][content], meta[property=og:video:url][content], meta[name=twitter:player:stream][content]")
            .forEach { element -> element.attr("content").trim().takeIf(String::isNotBlank)?.let { candidates += Candidate(it) } }
        document.select("[data-hls], [data-m3u8], [data-play-url], [data-video-url]").forEach { element ->
            listOf("data-hls", "data-m3u8", "data-play-url", "data-video-url").forEach { key ->
                element.attr(key).trim().takeIf(String::isNotBlank)?.let {
                    candidates += Candidate(it, playerType = if (key == "data-hls" || key == "data-m3u8") "customHls" else null)
                }
            }
        }

        // Keep Regex instances local. Kotlin/JS had emitted uninitialized object-backed regex
        // fields for this parser in browser tests, while local regex instances are portable.
        val configUrlPattern = Regex(
            """["']?(?:url|file|playurl|m3u8|hls)["']?\s*[:=]\s*["']([^"'<>]{8,8192})["']""", setOf(RegexOption.IGNORE_CASE)
        )
        val scriptElements = document.select("script:not([src])")
        for (scriptElement in scriptElements) {
            val script = scriptElement.data().ifBlank { scriptElement.html() }
            val isCustomHls = script.indexOf("customHls", ignoreCase = true) >= 0
            for (match in configUrlPattern.findAll(script)) {
                val raw = unescapePlainUrl(match.groupValues[1].trim())
                if (raw.startsWith("https://", ignoreCase = true) || raw.startsWith("/")) {
                    val isManifest = raw.substringBefore('?').indexOf(".m3u8", ignoreCase = true) >= 0
                    if (isManifest || isCustomHls) {
                        candidates += Candidate(raw, playerType = if (isCustomHls) "customHls" else null)
                    }
                }
            }
        }

        var lastFailure: ProviderException? = null
        for (candidate in candidates.distinctBy { Triple(it.uri, it.mimeType, it.playerType) }) {
            try {
                return fromDirectUri(
                    rawUri = candidate.uri,
                    baseUrl = baseUrl,
                    referer = referer,
                    displayName = displayName,
                    declaredMimeType = candidate.mimeType,
                    declaredPlayerType = candidate.playerType,
                )
            } catch (failure: ProviderException) {
                lastFailure = failure
            }
        }

        if (document.selectFirst("iframe[src]") != null) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "播放页使用了公开嵌入式播放器；尚未在当前页面发现直接媒体地址。",
                lastFailure,
                allowEndpointFailover = false,
            )
        }
        throw lastFailure ?: ProviderException(
            ProviderException.Reason.UNSUPPORTED_CAPABILITY,
            "播放页面没有公开声明可识别的 HTML5 或 customHls 媒体地址。",
            allowEndpointFailover = false,
        )
    }

    /** Returns one explicitly identifiable public player frame; callers must not recurse. */
    fun findPublicPlayerFrame(html: String, baseUrl: String): String? {
        if (html.isBlank() || html.length > MAX_HTML_CHARS) return null
        val document = try { Ksoup.parse(html = html, baseUri = baseUrl) } catch (_: Throwable) { return null }
        val frames = document.select("iframe[src]")
        val selected = frames.firstOrNull { frame ->
            val hint = (frame.attr("id") + " " + frame.attr("class") + " " + frame.attr("title")).lowercase()
            hint.indexOf("video") >= 0 || hint.indexOf("player") >= 0 || hint.indexOf("play") >= 0
        } ?: frames.singleOrNull() ?: return null
        val raw = selected.absUrl("src").ifBlank { selected.attr("src").trim() }
        return try { normalizePublicHttpsUrl(raw, baseUrl) } catch (_: ProviderException) { null }
    }

    fun fromDirectUri(
        rawUri: String,
        baseUrl: String,
        referer: String,
        displayName: String,
        declaredMimeType: String? = null,
        declaredPlayerType: String? = null,
    ): PlaybackSource {
        val uri = normalizePublicHttpsUrl(rawUri, baseUrl)
        val parsed = parseUrl(uri)
        val extension = parsed.encodedPath.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        val mime = declaredMimeType?.lowercase().orEmpty()
        val playerType = declaredPlayerType?.lowercase().orEmpty()

        val protocol = when {
            extension == "m4s" -> unsupported("检测到独立 m4s 分段。它不是完整播放清单，不能单独作为视频源。")
            extension == "m3u8" || mime.indexOf("mpegurl") >= 0 || playerType == "customhls" || playerType == "hls" -> PlaybackProtocol.HLS
            extension == "mpd" || mime.indexOf("dash+xml") >= 0 || playerType == "dash" -> PlaybackProtocol.DASH
            isProgressiveExtension(extension) || mime.startsWith("video/") -> PlaybackProtocol.PROGRESSIVE
            else -> unsupported("源站没有声明可识别的 HLS、DASH 或渐进式媒体类型。")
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

    private fun isProgressiveExtension(extension: String): Boolean = when (extension) {
        "mp4", "m4v", "mov", "webm", "mkv", "ts" -> true
        else -> false
    }

    private fun normalizePublicHttpsUrl(raw: String, baseUrl: String): String {
        val value = raw.trim()
        if (value.isEmpty() || value.length > MAX_URL_CHARS || value.any { it.isWhitespace() || it.code < 0x20 }) {
            invalid("媒体地址为空、过长或包含非法字符。")
        }
        val base = parseUrl(baseUrl)
        val origin = "https://${base.host}" + if (base.port != 443) ":${base.port}" else ""
        val basePath = base.encodedPath
        val directory = if (basePath.endsWith('/')) basePath else basePath.substringBeforeLast('/', "").let { if (it.isBlank()) "/" else "$it/" }
        val absolute = when {
            value.startsWith("https://", ignoreCase = true) -> value
            value.startsWith("http://", ignoreCase = true) -> unsupported("源站仅提供 HTTP 媒体地址；本阶段只接入 HTTPS。")
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> origin + value
            else -> origin + directory + value
        }
        val parsed = parseUrl(absolute)
        val host = parsed.host.lowercase().trimEnd('.')
        val hasColon = host.indexOf(':') >= 0
        val allNumericOrDots = host.isNotEmpty() && host.all { it.isDigit() || it == '.' }
        val looksLikeIp = hasColon || allNumericOrDots
        val forbiddenHost = host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".lan") || host.endsWith(".home")
        if (parsed.protocol.name != "https" || host.isBlank() || host.indexOf('.') < 0 || looksLikeIp || forbiddenHost ||
            parsed.port != 443 || !parsed.user.isNullOrEmpty() || !parsed.password.isNullOrEmpty() || parsed.fragment.isNotEmpty()
        ) invalid("媒体地址不是允许的公开 HTTPS 地址。")
        return parsed.toString()
    }

    private fun unescapePlainUrl(value: String): String = value
        .replace("\\/", "/")
        .replace("\\u0026", "&", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)

    private fun parseUrl(value: String): Url = try { Url(value) } catch (failure: Throwable) {
        throw ProviderException(ProviderException.Reason.INVALID_DATA, "媒体地址不是有效 URL。", failure, allowEndpointFailover = false)
    }

    private fun invalid(message: String): Nothing = throw ProviderException(ProviderException.Reason.INVALID_DATA, message, allowEndpointFailover = false)
    private fun unsupported(message: String): Nothing = throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, message, allowEndpointFailover = false)

    private const val MAX_HTML_CHARS = 1_500_000
    private const val MAX_URL_CHARS = 8_192
}
