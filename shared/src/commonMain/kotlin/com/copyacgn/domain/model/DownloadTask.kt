package com.copyacgn.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DownloadContentType { LIGHT_NOVEL, MANGA, ANIME }
@Serializable
enum class DownloadFormat { EPUB, CBZ, MP4 }
@Serializable
enum class DownloadStatus { QUEUED, PREPARING, DOWNLOADING, PAUSED, PACKAGING, VERIFYING, COMPLETED, FAILED, CANCELLED }

/** A durable task record. Source adapters must only provide resources the source permits downloading. */
@Serializable
data class DownloadTask(
    val id: String,
    val contentId: String,
    val contentTitle: String,
    val contentType: DownloadContentType,
    val sourceId: String,
    val outputFormat: DownloadFormat,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progressBytes: Long = 0L,
    val totalBytes: Long? = null,
    val outputPath: String? = null,
    /** Stable section identity; nullable to keep R10 task records readable. */
    val itemId: String? = null,
    val groupId: String? = null,
    val itemTitle: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = createdAtEpochMs,
    val errorMessage: String? = null,
) {
    init {
        require(id.isNotBlank() && contentId.isNotBlank() && contentTitle.isNotBlank() && sourceId.isNotBlank())
        require(progressBytes >= 0L)
        require(totalBytes == null || totalBytes >= 0L)
        require(createdAtEpochMs >= 0L && updatedAtEpochMs >= createdAtEpochMs)
        require(outputPath == null || outputPath.isNotBlank())
        require(itemId == null || (itemId.isNotBlank() && itemId.length <= 512))
        require(groupId == null || (groupId.isNotBlank() && groupId.length <= 512))
        require(itemTitle == null || (itemTitle.isNotBlank() && itemTitle.length <= 300))
        require(when (contentType) {
            DownloadContentType.LIGHT_NOVEL -> outputFormat == DownloadFormat.EPUB
            DownloadContentType.MANGA -> outputFormat == DownloadFormat.CBZ
            DownloadContentType.ANIME -> outputFormat == DownloadFormat.MP4
        }) { "Download format does not match content type." }
        require(status == DownloadStatus.COMPLETED || outputPath == null) { "Only completed tasks may expose an output path." }
    }
}
