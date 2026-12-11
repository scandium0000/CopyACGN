// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.NovelVolumeContent

/** Converts already-loaded reader content into a package request, without fetching new data. */
object ReaderDownloadRequestFactory {
    fun mangaChapter(
        contentId: ContentId,
        sourceId: String,
        workTitle: String,
        chapter: MangaChapterContent,
        sourceDownloadAllowed: Boolean,
    ): DownloadRequest {
        require(sourceDownloadAllowed) { "该数据源尚未确认允许下载漫画页面。" }
        val resources = chapter.pages.mapIndexed { index, page ->
            val extension = imageExtension(page.imageUrl)
            DownloadResource(
                fileName = "${(index + 1).toString().padStart(4, '0')}.$extension",
                url = page.imageUrl,
                mimeType = imageMime(extension),
            )
        }
        return DownloadRequest(
            title = "$workTitle - ${chapter.title}",
            packageType = DownloadPackage.CBZ,
            resources = resources,
            contentId = contentId.value,
            sourceId = sourceId,
            contentType = DownloadContentType.MANGA,
            downloadPermissionConfirmed = sourceDownloadAllowed,
        )
    }

    fun novelVolume(
        contentId: ContentId,
        sourceId: String,
        workTitle: String,
        author: String,
        volume: NovelVolumeContent,
        sourceDownloadAllowed: Boolean,
        coverUrl: String? = null,
    ): DownloadRequest {
        require(sourceDownloadAllowed) { "该数据源尚未确认允许下载轻小说正文。" }
        require(!volume.isLocked) { "受限制的分卷不能加入离线下载。" }
        val imageResources = mutableListOf<DownloadResource>()
        val coverResource = coverUrl?.takeIf { it.isNotBlank() }?.let { url ->
            require(url.startsWith("https://", true)) { "轻小说封面必须使用 HTTPS。" }
            val extension = imageExtension(url)
            DownloadResource(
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
                        val imageName = "illustration-${(++imageIndex).toString().padStart(3, '0')}.$extension"
                        append("<figure><img src=\"../Images/$imageName\" alt=\"${xml(block.caption)}\"/><figcaption>${xml(block.caption)}</figcaption></figure>")
                        imageResources += DownloadResource(
                            fileName = "OEBPS/Images/$imageName",
                            url = block.imageUrl,
                            mimeType = imageMime(extension),
                        )
                    }
                }
            }
            append("</body></html>")
        }
        val chapterResource = DownloadResource(
            fileName = "OEBPS/Text/volume-${safeFilePart(volume.volumeId.value)}.xhtml",
            mimeType = "application/xhtml+xml",
            textContent = body,
        )
        return DownloadRequest(
            title = "$workTitle - ${volume.title}",
            packageType = DownloadPackage.EPUB,
            resources = listOfNotNull(chapterResource, coverResource) + imageResources,
            contentId = contentId.value,
            sourceId = sourceId,
            contentType = DownloadContentType.LIGHT_NOVEL,
            author = author,
            description = "由 CopyACGN 离线打包。",
            downloadPermissionConfirmed = sourceDownloadAllowed,
        )
    }

    fun animeEpisode(
        contentId: ContentId,
        sourceId: String,
        workTitle: String,
        episodeTitle: String,
        directMp4Url: String,
        sourceDownloadAllowed: Boolean,
    ): DownloadRequest {
        require(sourceDownloadAllowed) { "该动漫数据源尚未确认允许下载视频文件。" }
        val path = directMp4Url.substringBefore('?').substringBefore('#').lowercase()
        require(directMp4Url.startsWith("https://", true) && path.endsWith(".mp4")) {
            "只接受来源明确提供的 HTTPS 直连 MP4 文件；HLS/DASH 播放清单不能改名为 MP4。"
        }
        return DownloadRequest(
            title = "$workTitle - $episodeTitle",
            packageType = DownloadPackage.MP4,
            resources = listOf(DownloadResource("video.mp4", directMp4Url, "video/mp4")),
            contentId = contentId.value,
            sourceId = sourceId,
            contentType = DownloadContentType.ANIME,
            downloadPermissionConfirmed = sourceDownloadAllowed,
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

    private fun safeFilePart(value: String): String = value.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80).ifBlank { "volume" }
    private fun xml(value: String): String = value.filter { it == '\n' || it == '\r' || it == '\t' || it.code >= 0x20 }
        .replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
}
