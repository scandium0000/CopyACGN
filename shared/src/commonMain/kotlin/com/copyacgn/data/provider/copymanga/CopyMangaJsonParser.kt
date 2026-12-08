/*
 * Adapted from sui1559/Copycopy CopyMangaParser.kt at
 * cd5e8a0b1c8184055e01b1e72b39af1fa92d2819.
 * Copyright (c) 2026 CopyCopy Contributors.
 * Licensed under the MIT License; see licenses/Copycopy-MIT.txt.
 *
 * Changes: original domain mapping, strict boundary validation, stable CopyACGN
 * identifiers, explicit provider errors, and no text conversion at this layer.
 */
package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.MangaPage
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.ProviderException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import io.ktor.http.Url

internal data class CopyMetadata(
    val summary: WorkSummary,
    val description: String,
    val tags: List<String>,
    val status: WorkStatus,
    val chapterGroup: String = "default",
)

internal data class CopyPage(
    val items: List<WorkSummary>,
    val total: Int,
    val offset: Int,
    val limit: Int,
)

internal data class CopyChapterItem(
    val id: String,
    val title: String,
    val index: Int,
)

internal data class CopyChapterBatch(
    val items: List<CopyChapterItem>,
    val total: Int,
)

internal data class CopyVolumeItem(
    val id: String,
    val title: String,
    val index: Int,
)

internal data class CopyNovelEntry(
    val name: String,
    val contentType: Int,
    val imageUrl: String? = null,
    val startLine: Int = -1,
    val endLine: Int = -1,
)

internal data class CopyNovelVolumeMetadata(
    val volumeId: String,
    val volumeName: String,
    val previousVolumeId: String?,
    val nextVolumeId: String?,
    val textUrl: String,
    val encoding: String,
    val isLocked: Boolean,
    val entries: List<CopyNovelEntry>,
)

internal object CopyMangaJsonParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun unwrapResults(body: String): JsonObject {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (error: Throwable) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "云端 JSON 无法解析。", error)
        } ?: throw ProviderException(ProviderException.Reason.INVALID_DATA, "云端响应不是 JSON 对象。")

        val code = root.int("code", -1)
        if (code != 200) {
            val message = root.string("message")
                .ifBlank { root.obj("results")?.string("detail").orEmpty() }
                .take(160)
            val reason = when (code) {
                401, 403 -> ProviderException.Reason.UNAUTHORIZED
                404 -> ProviderException.Reason.NOT_FOUND
                429 -> ProviderException.Reason.RATE_LIMITED
                else -> ProviderException.Reason.UNAVAILABLE
            }
            throw ProviderException(
                reason = reason,
                message = "云端接口返回错误（code=$code）：$message",
                allowEndpointFailover = false,
            )
        }
        return root.obj("results")
            ?: throw ProviderException(ProviderException.Reason.INVALID_DATA, "云端响应缺少 results。")
    }

    fun parsePagedSummaries(
        results: JsonObject,
        type: ContentType,
        nestedKey: String?,
        offset: Int,
        limit: Int,
    ): CopyPage {
        val rawItems = results.array("list")
        val items = rawItems.mapNotNull { element ->
            val obj = element.asObject() ?: return@mapNotNull null
            val target = if (nestedKey == null) obj else obj.obj(nestedKey) ?: obj
            parseSummary(target, type)
        }
        if (rawItems.isNotEmpty() && items.isEmpty()) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "云端作品列表全部缺少必要字段。")
        }
        return CopyPage(
            items = items,
            total = results.int("total", items.size).coerceAtLeast(0),
            offset = offset,
            limit = limit,
        )
    }

    fun parseMangaDetail(results: JsonObject): CopyMetadata {
        val comic = results.obj("comic") ?: results
        val groups = results.obj("groups") ?: comic.obj("groups")
        val firstGroup = groups?.entries?.firstNotNullOfOrNull { (key, value) ->
            val group = value.asObject() ?: return@firstNotNullOfOrNull null
            group.string("path_word").ifBlank { key }.takeIf { it.isNotBlank() }
        } ?: "default"
        return parseDetail(comic, ContentType.MANGA, firstGroup)
    }

    fun parseNovelDetail(results: JsonObject): CopyMetadata =
        parseDetail(results.obj("book") ?: results, ContentType.LIGHT_NOVEL)

    fun parseMangaChapters(results: JsonObject): CopyChapterBatch {
        val rawItems = results.array("list")
        val items = rawItems.mapNotNull { element ->
            val obj = element.asObject() ?: return@mapNotNull null
            val id = obj.string("uuid")
            val title = obj.string("name")
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            CopyChapterItem(id = id, title = title, index = obj.int("index", 0))
        }
        if (rawItems.isNotEmpty() && items.isEmpty()) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "漫画目录全部缺少必要字段。")
        }
        return CopyChapterBatch(items, results.int("total", items.size).coerceAtLeast(0))
    }

    fun parseNovelVolumes(results: JsonObject): List<CopyVolumeItem> {
        val rawItems = results.array("list")
        val volumes = rawItems.mapNotNull { element ->
            val obj = element.asObject() ?: return@mapNotNull null
            val id = obj.string("id")
            val title = obj.string("name")
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            CopyVolumeItem(id = id, title = title, index = obj.int("index", 0))
        }
        if (rawItems.isNotEmpty() && volumes.isEmpty()) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "小说分卷全部缺少必要字段。")
        }
        return volumes
    }

    /** Parses the public chapter response and preserves provider page order metadata when present. */
    fun parseMangaChapterContent(results: JsonObject, requestedChapterId: ChapterId): MangaChapterContent {
        val chapter = results.obj("chapter") ?: results
        val rawContents = chapter.array("contents")
        if (rawContents.size > MAX_MANGA_PAGES) invalid("漫画章节页数超过当前安全上限。")

        val candidates = rawContents.mapNotNull { element ->
            val obj = element.asObject() ?: return@mapNotNull null
            safeRemoteUrl(obj.string("url"))
        }
        if (rawContents.isNotEmpty() && candidates.isEmpty()) invalid("漫画章节未包含有效的 HTTPS 图片地址。")
        if (candidates.isEmpty()) invalid("漫画章节没有可显示的图片页。")

        val wordOrder = chapter.array("words").mapNotNull { element ->
            (element as? JsonPrimitive)?.intOrNull
        }
        val orderedUrls = if (wordOrder.size == candidates.size && wordOrder.isNotEmpty()) {
            candidates.indices.map { index -> Triple(wordOrder[index], index, candidates[index]) }
                .sortedWith(compareBy<Triple<Int, Int, String>> { it.first }.thenBy { it.second })
                .map { it.third }
        } else {
            candidates
        }
        val actualId = chapter.string("uuid").ifBlank { requestedChapterId.value }
        val title = chapter.string("name").trim().ifBlank { requestedChapterId.value }
        return MangaChapterContent(
            chapterId = ChapterId(actualId),
            title = title,
            previousChapterId = chapter.string("prev").ifBlank { null }?.let(::ChapterId),
            nextChapterId = chapter.string("next").ifBlank { null }?.let(::ChapterId),
            isLongStrip = chapter.boolean("is_long"),
            pages = orderedUrls.mapIndexed { index, url ->
                MangaPage(id = "$actualId:page:$index", index = index, imageUrl = url)
            },
        )
    }

    /** Parses public volume metadata. Locked volumes are returned without a text request. */
    fun parseNovelVolumeMetadata(results: JsonObject, requestedVolumeId: VolumeId): CopyNovelVolumeMetadata {
        val volume = results.obj("volume") ?: results
        val entries = volume.array("contents").mapNotNull { element ->
            val obj = element.asObject() ?: return@mapNotNull null
            val contentType = obj.int("content_type", 0)
            CopyNovelEntry(
                name = obj.string("name").trim(),
                contentType = contentType,
                imageUrl = if (contentType == 2) safeRemoteUrl(obj.string("content")) else null,
                startLine = obj.int("start_lines", -1),
                endLine = obj.int("end_lines", -1),
            )
        }
        if (entries.size > MAX_NOVEL_ENTRIES) invalid("轻小说分卷结构超过当前安全上限。")
        val volumeId = volume.string("id").ifBlank { requestedVolumeId.value }
        return CopyNovelVolumeMetadata(
            volumeId = volumeId,
            volumeName = volume.string("name").trim().ifBlank { volumeId },
            previousVolumeId = volume.string("prev").ifBlank { null },
            nextVolumeId = volume.string("next").ifBlank { null },
            textUrl = safeRemoteUrl(volume.string("txt_addr")).orEmpty(),
            encoding = volume.string("txt_encoding").trim().ifBlank { "UTF-8" },
            isLocked = results.boolean("is_lock") || volume.boolean("is_lock"),
            entries = entries,
        )
    }

    private fun invalid(message: String): Nothing = throw ProviderException(
        ProviderException.Reason.INVALID_DATA,
        message,
        allowEndpointFailover = false,
    )

    private const val MAX_MANGA_PAGES = 2_000
    private const val MAX_NOVEL_ENTRIES = 2_000

    private fun parseDetail(obj: JsonObject, type: ContentType, chapterGroup: String = "default"): CopyMetadata {
        val summary = parseSummary(obj, type)
            ?: throw ProviderException(ProviderException.Reason.INVALID_DATA, "作品详情缺少 ID 或标题。")
        return CopyMetadata(
            summary = summary,
            description = obj.string("brief").trim(),
            tags = obj.array("theme").mapNotNull { element ->
                element.asObject()?.string("name")?.trim()?.takeIf { it.isNotBlank() }
            }.distinct(),
            status = parseStatus(obj.obj("status")?.string("display").orEmpty()),
            chapterGroup = chapterGroup,
        )
    }

    private fun parseSummary(obj: JsonObject, type: ContentType): WorkSummary? {
        val pathWord = obj.string("path_word")
        val title = obj.string("name").trim()
        if (pathWord.isBlank() || title.isBlank()) return null
        require(pathWord.length <= 128 && pathWord.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            "Provider path_word contains unsupported characters."
        }
        val authors = obj.array("author").mapNotNull { element ->
            element.asObject()?.string("name")?.trim()?.takeIf { it.isNotBlank() }
        }.distinct()
        val kind = when (type) {
            ContentType.MANGA -> "manga"
            ContentType.LIGHT_NOVEL -> "novel"
            ContentType.ANIME -> throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "CopyManga does not provide anime metadata.",
            )
        }
        return WorkSummary(
            id = ContentId("copymanga:$kind:$pathWord"),
            type = type,
            title = title,
            authors = authors,
            coverUrl = safeRemoteUrl(obj.string("cover")),
        )
    }

    private fun parseStatus(display: String): WorkStatus = when {
        display.contains("完结") -> WorkStatus.COMPLETED
        display.contains("连载") -> WorkStatus.ONGOING
        display.contains("休") || display.contains("暂停") -> WorkStatus.HIATUS
        else -> WorkStatus.UNKNOWN
    }

    private fun safeRemoteUrl(raw: String): String? {
        val value = raw.trim()
        if (value.isBlank() || value.length > MAX_REMOTE_URL_CHARS) return null
        val normalized = when {
            value.startsWith("https://", ignoreCase = true) -> "https://" + value.substringAfter("://")
            value.startsWith("//") -> "https:$value"
            else -> return null
        }
        val parsed = try {
            Url(normalized)
        } catch (_: Throwable) {
            return null
        }
        val host = parsed.host.lowercase().trimEnd('.')
        val looksLikeIpAddress = host.contains(':') || host.matches(Regex("[0-9.]+"))
        if (parsed.protocol.name != "https" || parsed.port != 443 || parsed.user.isNullOrEmpty().not() ||
            parsed.password.isNullOrEmpty().not() || parsed.fragment.isNotEmpty() || looksLikeIpAddress ||
            !host.contains('.') || host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".lan") || host.endsWith(".home")
        ) return null
        return parsed.toString()
    }

    private const val MAX_REMOTE_URL_CHARS = 4_096

    private fun JsonElement.asObject(): JsonObject? = this as? JsonObject
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())

    private fun JsonObject.string(key: String): String {
        val element = this[key] ?: return ""
        if (element is JsonNull) return ""
        return (element as? JsonPrimitive)?.content ?: ""
    }

    private fun JsonObject.int(key: String, fallback: Int = 0): Int {
        val element = this[key] as? JsonPrimitive ?: return fallback
        return element.intOrNull ?: element.content.toIntOrNull() ?: fallback
    }

    private fun JsonObject.boolean(key: String): Boolean {
        val element = this[key] as? JsonPrimitive ?: return false
        return element.content == "true" || element.content == "1"
    }
}
