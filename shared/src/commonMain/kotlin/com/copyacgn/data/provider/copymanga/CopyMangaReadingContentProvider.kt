package com.copyacgn.data.provider.copymanga

import com.copyacgn.data.cloud.CloudNetwork
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.provider.ProviderException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reading adapter that reuses CopyMangaProvider's configured HTTPS network runtime and mirror
 * selection. It intentionally excludes authentication, WebView, cookies, and locked-content
 * fallback paths.
 */
internal class CopyMangaReadingContentProvider(
    private val network: CloudNetwork,
    private val mirrorSelection: () -> CopyMangaMirrorSelection,
) {
    private val cacheMutex = Mutex()
    private val mangaCache = linkedMapOf<String, MangaChapterContent>()
    private val novelCache = linkedMapOf<String, NovelVolumeContent>()

    suspend fun mangaChapterContent(contentId: ContentId, chapterId: ChapterId): MangaChapterContent {
        val pathWord = parseWorkPath(contentId, "manga")
        requireSafeSegment(chapterId.value, "chapter ID")
        val key = "${contentId.value}:${chapterId.value}"
        cacheMutex.withLock { mangaCache[key]?.let { return it } }

        val selection = mirrorSelection()
        val content = try {
            val results = network.getJson(
                CopyMangaEndpoints.mangaChannel(selection),
                "/api/v3/comic/$pathWord/chapter/${chapterId.value}",
                mapOf("platform" to "3"),
                CopyMangaJsonParser::unwrapResults,
            )
            CopyMangaJsonParser.parseMangaChapterContent(results, chapterId)
        } catch (failure: ProviderException) {
            if (!shouldTryMangaFallback(failure)) throw failure
            val apiResults = requestMangaFallback(pathWord, chapterId, selection)
            CopyMangaJsonParser.parseMangaChapterContent(apiResults, chapterId)
        }

        cacheMutex.withLock {
            if (mangaCache.size >= MAX_MANGA_CACHE_ENTRIES) mangaCache.clear()
            mangaCache[key] = content
        }
        return content
    }

    private suspend fun requestMangaFallback(
        pathWord: String,
        chapterId: ChapterId,
        selection: CopyMangaMirrorSelection,
    ) = try {
        network.getJson(
            CopyMangaEndpoints.apiChannel(selection),
            "/api/v3/comic/$pathWord/chapter2/${chapterId.value}",
            mapOf("platform" to "3"),
            CopyMangaJsonParser::unwrapResults,
        )
    } catch (failure: ProviderException) {
        if (!shouldTryMangaFallback(failure)) throw failure
        network.getJson(
            CopyMangaEndpoints.apiChannel(selection),
            "/api/v3/comic/$pathWord/chapter/${chapterId.value}",
            mapOf("platform" to "3"),
            CopyMangaJsonParser::unwrapResults,
        )
    }

    suspend fun novelVolumeContent(contentId: ContentId, volumeId: VolumeId): NovelVolumeContent {
        val pathWord = parseWorkPath(contentId, "novel")
        requireSafeSegment(volumeId.value, "volume ID")
        val key = "${contentId.value}:${volumeId.value}"
        cacheMutex.withLock { novelCache[key]?.let { return it } }

        val selection = mirrorSelection()
        val results = network.getJson(
            CopyMangaEndpoints.apiChannel(selection),
            "/api/v3/book/$pathWord/volume/${volumeId.value}",
            mapOf("platform" to "3"),
            CopyMangaJsonParser::unwrapResults,
        )
        val metadata = CopyMangaJsonParser.parseNovelVolumeMetadata(results, volumeId)
        val content = if (metadata.isLocked) {
            CopyMangaNovelTextParser.parse(metadata, "")
        } else {
            if (metadata.textUrl.isBlank()) {
                throw ProviderException(
                    ProviderException.Reason.INVALID_DATA,
                    "轻小说分卷缺少有效的 HTTPS 正文地址。",
                    allowEndpointFailover = false,
                )
            }
            val text = network.getExternalText(
                rawUrl = metadata.textUrl,
                charsetName = metadata.encoding,
                maxBytes = MAX_NOVEL_TEXT_BYTES,
            )
            CopyMangaNovelTextParser.parse(metadata, text)
        }

        cacheMutex.withLock {
            if (novelCache.size >= MAX_NOVEL_CACHE_ENTRIES) novelCache.clear()
            novelCache[key] = content
        }
        return content
    }

    private fun shouldTryMangaFallback(failure: ProviderException): Boolean =
        failure.reason == ProviderException.Reason.NOT_FOUND ||
            (failure.allowEndpointFailover && failure.reason in MANGA_FALLBACK_REASONS)

    private fun parseWorkPath(contentId: ContentId, expectedKind: String): String {
        val parts = contentId.value.split(':', limit = 3)
        if (parts.size != 3 || parts[0] != CopyMangaProvider.PROVIDER_ID.value || parts[1] != expectedKind) {
            throw ProviderException(ProviderException.Reason.NOT_FOUND, "作品 ID 与 CopyManga $expectedKind 内容不匹配。")
        }
        requireSafeSegment(parts[2], "work ID")
        return parts[2]
    }

    private fun requireSafeSegment(value: String, label: String) {
        if (value.isBlank() || value.length > 128 || value.any { !it.isLetterOrDigit() && it != '-' && it != '_' }) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "$label 包含无效字符。",
                allowEndpointFailover = false,
            )
        }
    }

    private companion object {
        val MANGA_FALLBACK_REASONS = setOf(
            ProviderException.Reason.NOT_FOUND,
            ProviderException.Reason.INVALID_DATA,
            ProviderException.Reason.UNAVAILABLE,
        )
        const val MAX_MANGA_CACHE_ENTRIES = 8
        const val MAX_NOVEL_CACHE_ENTRIES = 4
        const val MAX_NOVEL_TEXT_BYTES = 20_000_000L
    }
}
