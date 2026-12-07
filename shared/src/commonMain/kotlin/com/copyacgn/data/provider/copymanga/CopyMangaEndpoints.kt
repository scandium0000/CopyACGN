package com.copyacgn.data.provider.copymanga

import com.copyacgn.data.cloud.CloudChannel
import com.copyacgn.data.cloud.CloudEndpoint

/**
 * CopyManga mirror channels. The selected endpoint is moved to the first
 * position; other registered endpoints remain available as automatic fallbacks.
 */
internal object CopyMangaEndpoints {
    private val mangaMirrors = CopyMangaMirrorCatalog.mapiMirrors
    private val apiOrigins = CopyMangaMirrorCatalog.apiMirrors

    /** Compatibility accessor for tests and callers using the default selection. */
    val mangaChannel: CloudChannel
        get() = mangaChannel(CopyMangaMirrorSelection())

    /** Compatibility accessor for tests and callers using the default selection. */
    val apiChannel: CloudChannel
        get() = apiChannel(CopyMangaMirrorSelection())

    fun mangaChannel(selection: CopyMangaMirrorSelection): CloudChannel {
        val endpoints = prioritized(mangaMirrors, selection.mapiMirrorId)
        return CloudChannel(
            id = "manga-mirror",
            endpoints = endpoints,
            maxCandidates = minOf(3, endpoints.size),
            preferFirstEndpoint = true,
            headers = mapOf(
                "platform" to "3",
                "webp" to "1",
                "version" to "2024.04.28",
                "X-Requested-With" to "com.manga2020.app",
                "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            ),
        )
    }

    fun apiChannel(selection: CopyMangaMirrorSelection): CloudChannel {
        val endpoints = prioritized(apiOrigins, selection.apiMirrorId)
        return CloudChannel(
            id = "official-api",
            endpoints = endpoints,
            maxCandidates = minOf(3, endpoints.size),
            preferFirstEndpoint = true,
            headers = mapOf(
                "User-Agent" to "COPY/3.1.1",
                "source" to "copyApp",
                "platform" to "3",
                "version" to "3.1.1",
                "versioncode" to "85",
                "region" to "1",
                "webp" to "1",
                "Referer" to "com.copymanga.app-3.1.1",
            ),
        )
    }

    private fun prioritized(
        options: List<CopyMangaMirrorOption>,
        selectedId: String,
    ): List<CloudEndpoint> {
        val selected = options.firstOrNull { it.id == selectedId } ?: options.first()
        return (listOf(selected) + options.filterNot { it.id == selected.id })
            .map { CloudEndpoint(it.baseUrl) }
    }

    fun testChannel(vararg origins: String): CloudChannel = CloudChannel(
        id = "test",
        endpoints = origins.map(::CloudEndpoint),
        maxCandidates = origins.size,
    )
}
