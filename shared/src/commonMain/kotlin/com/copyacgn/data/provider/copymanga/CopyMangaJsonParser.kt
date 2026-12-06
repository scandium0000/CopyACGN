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

import com.copyacgn.domain.model.ContentId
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
        return when {
            value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            else -> null
        }
    }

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
}
