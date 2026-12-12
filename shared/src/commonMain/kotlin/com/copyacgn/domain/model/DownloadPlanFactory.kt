// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.domain.model

/** Converts already-resolved, source-permitted content into neutral package plans. */
object DownloadPlanFactory {
    fun mangaChapter(
        contentId: ContentId,
        sourceId: String,
        workTitle: String,
        chapter: MangaChapterContent,
    ): DownloadPlan {
        val resources = chapter.pages.mapIndexed { index, page ->
            val extension = imageExtension(page.imageUrl)
            DownloadPlanResource(
                fileName = "${(index + 1).toString().padStart(4, '0')}.$extension",
                url = page.imageUrl,
                mimeType = imageMime(extension),
            )
        }
        return DownloadPlan(
            title = "$workTitle - ${chapter.title}",
            contentId = contentId.value,
            sourceId = sourceId,
            contentType = DownloadContentType.MANGA,
            outputFormat = DownloadFormat.CBZ,
            resources = resources,
        )
    }

    fun novelVolume(
        contentId: ContentId,
        sourceId: String,
        workTitle: String,
        author: String,
        volume: NovelVolumeContent,
        coverUrl: String? = null,
    ): DownloadPlan {
        require(!volume.isLocked) { "受限制的分卷不能加入离线下载。" }
        val images = mutableListOf<DownloadPlanResource>()
        val cover = coverUrl?.takeIf(String::isNotBlank)?.let { url ->
            require(url.startsWith("https://", true)) { "轻小说封面必须使用 HTTPS。" }
            val extension = imageExtension(url)
            DownloadPlanResource(
                fileName = "OEBPS/Images/cover.$extension",
                url = url,
                mimeType = imageMime(extension),
                isCover = true,
            )
        }
        val body = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
            append("<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>${xml(volume.title)}</title><link rel=\"stylesheet\" type=\"text/css\" href=\"../Styles/book.css\"/></head><body>")
            append("<h1>${xml(volume.title)}</h1>")
            var imageIndex = 0
            volume.blocks.forEach { block ->
                when (block) {
                    is NovelContentBlock.Heading -> append("<h2>${xml(block.title)}</h2>")
                    is NovelContentBlock.Paragraph -> append("<p>${xml(block.text).replace("\n", "<br/>")}</p>")
                    is NovelContentBlock.Illustration -> {
                        val extension = imageExtension(block.imageUrl)
                        val name = "illustration-${(++imageIndex).toString().padStart(3, '0')}.$extension"
                        append("<figure><img src=\"../Images/$name\" alt=\"${xml(block.caption)}\"/><figcaption>${xml(block.caption)}</figcaption></figure>")
                        images += DownloadPlanResource(
                            fileName = "OEBPS/Images/$name",
                            url = block.imageUrl,
                            mimeType = imageMime(extension),
                        )
                    }
                }
            }
            append("</body></html>")
        }
        val chapter = DownloadPlanResource(
            fileName = "OEBPS/Text/volume-${safeFilePart(volume.volumeId.value)}.xhtml",
            mimeType = "application/xhtml+xml",
            textContent = body,
        )
        return DownloadPlan(
            title = "$workTitle - ${volume.title}",
            contentId = contentId.value,
            sourceId = sourceId,
            contentType = DownloadContentType.LIGHT_NOVEL,
            outputFormat = DownloadFormat.EPUB,
            author = author,
            description = "由 CopyACGN 离线打包。",
            resources = listOfNotNull(chapter, cover) + images,
        )
    }

    fun animeHls(
        contentId: ContentId,
        sourceId: String,
        workTitle: String,
        episodeTitle: String,
        manifestUrl: String,
        requestHeaders: Map<String, String>,
        expiresAtEpochMs: Long? = null,
    ): DownloadPlan {
        require(manifestUrl.startsWith("https://", true)) { "HLS 播放清单必须使用 HTTPS。" }
        require(manifestUrl.length <= 8_192 && manifestUrl.none { it.isWhitespace() || it.code < 0x20 }) {
            "HLS 播放清单地址无效。"
        }
        require(requestHeaders.size <= 32)
        require(expiresAtEpochMs == null || expiresAtEpochMs > 0L) { "HLS 播放地址过期时间无效。" }
        requestHeaders.forEach { (name, value) ->
            require(name.isNotBlank() && name.length <= 128 && name.none { it == '\r' || it == '\n' })
            require(value.length <= 4_096 && value.none { it == '\r' || it == '\n' })
        }
        return DownloadPlan(
            title = "$workTitle - $episodeTitle",
            contentId = contentId.value,
            sourceId = sourceId,
            contentType = DownloadContentType.ANIME,
            outputFormat = DownloadFormat.MP4,
            hlsManifestUrl = manifestUrl,
            requestHeaders = requestHeaders,
            expiresAtEpochMs = expiresAtEpochMs,
        )
    }

    private fun imageExtension(url: String): String = when (
        url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
    ) {
        "jpeg" -> "jpg"
        "jpg", "png", "webp", "gif" -> url.substringBefore('?').substringBefore('#').substringAfterLast('.').lowercase()
        else -> "jpg"
    }

    private fun imageMime(extension: String): String = when (extension) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/jpeg"
    }

    private fun safeFilePart(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80).ifBlank { "volume" }

    private fun xml(value: String): String = value
        .filter { it == '\n' || it == '\r' || it == '\t' || it.code >= 0x20 }
        .replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
}
