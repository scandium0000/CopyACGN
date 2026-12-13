// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.domain.model

/** One entry selected from a work detail page. groupId is the anime playback-line ID when relevant. */
data class DownloadSelectionItem(
    val id: String,
    val title: String,
    val groupId: String? = null,
) {
    val key: String get() = if (groupId.isNullOrBlank()) id else "$groupId::$id"
}

data class DetailDownloadSelection(
    val contentId: String,
    val workTitle: String,
    val author: String,
    val contentType: DownloadContentType,
    val items: List<DownloadSelectionItem>,
)

data class DownloadPlanResource(
    val fileName: String,
    val url: String? = null,
    val mimeType: String? = null,
    val textContent: String? = null,
    val isCover: Boolean = false,
)

/** Platform-neutral download plan passed from shared Compose UI to the Android WorkManager host. */
data class DownloadPlan(
    val title: String,
    val contentId: String,
    val sourceId: String,
    val contentType: DownloadContentType,
    val outputFormat: DownloadFormat,
    val author: String = "",
    val description: String = "",
    val resources: List<DownloadPlanResource> = emptyList(),
    val hlsManifestUrl: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val expiresAtEpochMs: Long? = null,
    /** Stable section identity carried into the durable download task. */
    val itemId: String? = null,
    val groupId: String? = null,
    val itemTitle: String? = null,
)
