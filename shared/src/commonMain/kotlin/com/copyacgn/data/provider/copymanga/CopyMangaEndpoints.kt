package com.copyacgn.data.provider.copymanga

import com.copyacgn.data.cloud.CloudChannel
import com.copyacgn.data.cloud.CloudEndpoint

/**
 * Development defaults transcribed from the reviewed Copycopy configuration.
 * Their presence is not an availability assertion or a production admission decision.
 */
internal object CopyMangaEndpoints {
    private val mangaMirrors = listOf(
        "https://mapi.hotmangasd.com",
        "https://mapi.fgjfghkkcenter.club",
        "https://mapi.hotmangasf.com",
        "https://mapi.fgjfghkk.club",
        "https://mapi.elfgjfghkk.club",
        "https://mapi.hotmangasg.com",
    ).map(::CloudEndpoint)

    private val apiOrigins = listOf(
        "https://api.copy202601.com",
        "https://api.copy2000.online",
        "https://api.2026copy.com",
        "https://api.mangacopy.com",
        "https://api.copy-manga.com",
    ).map(::CloudEndpoint)

    val mangaChannel = CloudChannel(
        id = "manga-mirror",
        endpoints = mangaMirrors,
        headers = mapOf(
            "platform" to "3",
            "webp" to "1",
            "version" to "2024.04.28",
            "X-Requested-With" to "com.manga2020.app",
            "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        ),
    )
    val apiChannel = CloudChannel(
        id = "official-api",
        endpoints = apiOrigins,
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

    fun testChannel(vararg origins: String): CloudChannel = CloudChannel(
        id = "test",
        endpoints = origins.map(::CloudEndpoint),
        maxCandidates = origins.size,
    )
}
