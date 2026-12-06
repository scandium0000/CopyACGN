package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.FilterDimension
import com.copyacgn.domain.provider.FilterGroup
import com.copyacgn.domain.provider.FilterOption
import com.copyacgn.domain.provider.FilterSelectionMode
import com.copyacgn.domain.provider.FilterTarget
import com.copyacgn.domain.provider.ProviderFilterOptions
import com.copyacgn.domain.provider.ProviderException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** Parser for the CopyManga filter payloads confirmed in Copycopy's ContentSource adapter. */
internal object CopyMangaFilterParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }
    private val sortOptions = listOf(
        FilterOption("-popular", "最热门"),
        FilterOption("-datetime_updated", "最新更新"),
        FilterOption("popular", "热度升序"),
    )

    fun parseMangaFilterOptions(body: String, providerId: ProviderId): ProviderFilterOptions =
        parseMangaFilterOptions(parseObject(body), providerId)

    fun parseNovelFilterOptions(body: String, providerId: ProviderId): ProviderFilterOptions =
        parseNovelFilterOptions(parseObject(body), providerId)

    fun parseMangaFilterOptions(root: JsonObject, providerId: ProviderId): ProviderFilterOptions {
        val themes = parseTags(root.array("theme"))
        val tops = root.array("top").mapNotNull { item ->
            val entry = item.obj() ?: return@mapNotNull null
            val value = entry.string("path_word")
            val label = entry.string("name")
            if (value !in setOf("finish", "korea", "west") || label.isBlank()) return@mapNotNull null
            FilterOption(value, label, entry.int("count")?.coerceAtLeast(0))
        }.distinctBy { it.value }
        val groups = buildList {
            add(FilterGroup(FilterDimension.GENRE, "漫画题材", FilterSelectionMode.SINGLE, themes))
            val regions = tops.filter { it.value in setOf("korea", "west") }
            val statuses = tops.filter { it.value == "finish" }
            if (regions.isNotEmpty()) add(FilterGroup(
                FilterDimension.REGION, "地区", FilterSelectionMode.SINGLE, regions,
                mutuallyExclusiveDimensions = setOf(FilterDimension.STATUS),
            ))
            if (statuses.isNotEmpty()) add(FilterGroup(
                FilterDimension.STATUS, "状态", FilterSelectionMode.SINGLE, statuses,
                mutuallyExclusiveDimensions = setOf(FilterDimension.REGION),
            ))
            add(FilterGroup(FilterDimension.SORT, "排序", FilterSelectionMode.SINGLE, sortOptions))
        }
        return ProviderFilterOptions(providerId, ContentType.MANGA, groups, setOf(FilterTarget.CATALOG))
    }

    /** The book theme/count endpoint returns a { list: [{name,path_word,count}] } payload. */
    fun parseNovelFilterOptions(root: JsonObject, providerId: ProviderId): ProviderFilterOptions {
        val themes = parseTags(root.array("list"))
        return ProviderFilterOptions(
            providerId = providerId,
            contentType = ContentType.LIGHT_NOVEL,
            targets = setOf(FilterTarget.CATALOG),
            groups = listOf(
                FilterGroup(FilterDimension.GENRE, "轻小说题材", FilterSelectionMode.SINGLE, themes),
                FilterGroup(
                    FilterDimension.SORT,
                    "排序",
                    FilterSelectionMode.SINGLE,
                    sortOptions.filter { it.value != "popular" },
                ),
            ),
        )
    }

    /** Fallback /api/v3/theme/comic/count only guarantees the dynamic theme list. */
    fun parseMangaThemeCountOptions(body: String, providerId: ProviderId): ProviderFilterOptions =
        parseMangaThemeCountOptions(parseObject(body), providerId)

    fun parseMangaThemeCountOptions(root: JsonObject, providerId: ProviderId): ProviderFilterOptions {
        val themes = parseTags(root.array("list"))
        return ProviderFilterOptions(
            providerId = providerId,
            contentType = ContentType.MANGA,
            targets = setOf(FilterTarget.CATALOG),
            groups = listOf(
                FilterGroup(FilterDimension.GENRE, "漫画题材", FilterSelectionMode.SINGLE, themes),
                FilterGroup(FilterDimension.SORT, "排序", FilterSelectionMode.SINGLE, sortOptions),
            ),
        )
    }

    private fun parseTags(items: JsonArray): List<FilterOption> = items.mapNotNull { item ->
        val entry = item.obj() ?: return@mapNotNull null
        val value = entry.string("path_word").trim()
        val label = entry.string("name").trim()
        if (value.isBlank() || label.isBlank() || value.length > 128) return@mapNotNull null
        FilterOption(value = value, label = label, count = entry.int("count")?.coerceAtLeast(0))
    }.distinctBy { it.value }

    private fun parseObject(body: String): JsonObject = try {
        json.parseToJsonElement(body).jsonObject
    } catch (failure: Throwable) {
        throw ProviderException(ProviderException.Reason.INVALID_DATA, "CopyManga filter response is not valid JSON.", failure)
    }

    private fun JsonElement.obj(): JsonObject? = this as? JsonObject
    private fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
    private fun JsonObject.string(key: String): String = this[key].stringOrNull().orEmpty()
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonElement?.stringOrNull(): String? = when (this) {
        null, JsonNull -> null
        is JsonPrimitive -> contentOrNull
        else -> null
    }
}
