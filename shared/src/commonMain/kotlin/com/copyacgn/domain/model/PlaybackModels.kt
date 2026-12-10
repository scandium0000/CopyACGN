// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

/** Stable identity for a request to play one episode from one provider line. */
@Serializable
data class PlaybackRequest(
    val contentId: ContentId,
    val episodeId: EpisodeId,
    val lineId: EpisodeLineId,
    /** Provider-declared public episode href; null for providers that do not need it. */
    val providerPath: String? = null,
) {
    init {
        require(contentId.value.isNotBlank()) { "Playback content ID must not be blank." }
        require(episodeId.value.isNotBlank()) { "Playback episode ID must not be blank." }
        require(lineId.value.isNotBlank()) { "Playback line ID must not be blank." }
        require(providerPath == null || (providerPath.startsWith("/") && !providerPath.startsWith("//") &&
            providerPath.length <= 2_048 && providerPath.none { it.isWhitespace() || it.code < 0x20 })) {
            "Playback provider path must be a bounded same-site path."
        }
    }
}

@Serializable
enum class PlaybackProtocol {
    HLS,
    DASH,
    PROGRESSIVE,
    UNKNOWN,
}

@Serializable
data class PlaybackSubtitleTrack(
    val uri: String,
    val language: String? = null,
    val label: String? = null,
    val mimeType: String? = null,
    val isDefault: Boolean = false,
) {
    init {
        require(uri.isSafeHttpUrl()) { "Subtitle URI must be an absolute HTTP(S) URL." }
        require(language == null || language.length <= 35) { "Subtitle language tag is too long." }
        require(label == null || label.length <= 160) { "Subtitle label is too long." }
        require(mimeType == null || (mimeType.isNotBlank() && mimeType.length <= 128)) {
            "Subtitle MIME type is invalid."
        }
    }
}

/**
 * Resolved network media. Request headers are kept out of UI state and logs because
 * providers may need short-lived authorization or referer headers for ordinary access.
 */
@Serializable
data class PlaybackSource(
    val uri: String,
    val protocol: PlaybackProtocol,
    val displayName: String,
    val mimeType: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val subtitles: List<PlaybackSubtitleTrack> = emptyList(),
    val expiresAtEpochMs: Long? = null,
) {
    init {
        require(uri.isSafeHttpUrl()) { "Playback URI must be an absolute HTTP(S) URL." }
        require(displayName.isNotBlank() && displayName.length <= 160) { "Playback source name is invalid." }
        require(mimeType == null || (mimeType.isNotBlank() && mimeType.length <= 128)) {
            "Playback MIME type is invalid."
        }
        require(requestHeaders.size <= 32) { "Too many playback request headers." }
        requestHeaders.forEach { (name, value) ->
            require(name.isNotBlank() && name.length <= 128 && name.none { it == '\r' || it == '\n' }) {
                "Playback request header name is invalid."
            }
            require(value.length <= 4_096 && value.none { it == '\r' || it == '\n' }) {
                "Playback request header value is invalid."
            }
        }
        require(subtitles.size <= 32) { "Too many subtitle tracks." }
        require(expiresAtEpochMs == null || expiresAtEpochMs > 0L) { "Playback source expiry must be positive." }
    }
}

private fun String.isSafeHttpUrl(): Boolean {
    val value = trim()
    if (value.length !in 9..8_192 || value.any(Char::isWhitespace)) return false
    if (!(value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true))) return false
    val authority = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    return authority.isNotBlank() && !authority.startsWith('.') && !authority.endsWith('.')
}
