package com.copyacgn.data.provider.bangumi

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkCredit
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.ProviderException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val BANGUMI_ANIME_TYPE = 2

internal data class BangumiTagOptions(
    val tags: Map<String, Int>,
    val metaTags: Set<String>,
)

internal object BangumiJsonParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    fun parsePage(body: String): Page<WorkSummary> {
        val root = parseObject(body)
        val data = root.array("data")
        val total = root.int("total") ?: throw invalid("Bangumi page is missing total.")
        val offset = root.int("offset") ?: 0
        // The metadata catalogue is safe-by-default: explicitly NSFW subjects are omitted.
        val eligible = data.mapNotNull { it.asObject() }.filter { it.boolean("nsfw") == false }
        val items = eligible.mapNotNull(::parseSummary)
        if (eligible.isNotEmpty() && items.isEmpty()) throw invalid("Bangumi page contains no valid subjects.")
        // Advance by source rows, not visible rows, so hidden NSFW entries are not repeated.
        val nextOffset = offset + data.size
        // Continue across a full source page even when every row is hidden by the safety filter.
        val next = nextOffset.takeIf { data.isNotEmpty() && it < total }?.toString()
        return Page(items = items.distinctBy { it.id }, nextCursor = next)
    }

    fun parseDetail(body: String, expectedId: String): WorkDetail {
        val root = parseObject(body)
        val id = root.int("id") ?: throw invalid("Bangumi subject is missing its ID.")
        if (id.toString() != expectedId) throw invalid("Bangumi detail ID did not match the requested subject.")
        val type = root.int("type")
        if (root.boolean("nsfw") != false) {
            throw ProviderException(ProviderException.Reason.NOT_FOUND, "This subject is hidden by the default content-safety filter.")
        }
        if (type != BANGUMI_ANIME_TYPE) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "This Bangumi subject is not an anime entry.")
        }
        val summary = parseSummary(root) ?: throw invalid("Bangumi subject is missing a title.")
        val tags = buildList {
            root.array("meta_tags").forEach { element -> element.stringOrNull()?.trim()?.takeIf(String::isNotEmpty)?.let(::add) }
            root.array("tags").forEach { element ->
                element.asObject()?.string("name")?.trim()?.takeIf(String::isNotEmpty)?.let(::add)
            }
        }.distinct()
        return WorkDetail(
            summary = summary,
            description = root.string("summary").trim(),
            tags = tags,
            status = WorkStatus.UNKNOWN,
            // Bangumi subject metadata is not a playback or episode-list API.
            structure = ContentStructure.Anime(seasons = emptyList(), episodes = emptyList()),
        )
    }

    fun parseTagOptions(body: String): BangumiTagOptions {
        val root = parseObject(body)
        val data = root.array("data")
        val tagCounts = linkedMapOf<String, Int>()
        val metaTags = linkedSetOf<String>()
        data.forEach subjectLoop@{ element ->
            val subject = element.asObject() ?: return@subjectLoop
            if (subject.boolean("nsfw") != false) return@subjectLoop
            subject.array("tags").forEach tagLoop@{ tagElement ->
                val tag = tagElement.asObject() ?: return@tagLoop
                val name = tag.string("name").trim()
                if (name.isBlank()) return@tagLoop
                val count = tag.int("count") ?: 0
                tagCounts[name] = (tagCounts[name] ?: 0) + count.coerceAtLeast(0)
            }
            subject.array("meta_tags").forEach metaTagLoop@{ tagElement ->
                val name = tagElement.stringOrNull()?.trim().orEmpty()
                if (name.isNotBlank()) metaTags += name
            }
        }
        return BangumiTagOptions(tagCounts, metaTags)
    }

    fun parseCredits(body: String): List<WorkCredit> {
        val root = try {
            json.parseToJsonElement(body) as? JsonArray
                ?: throw invalid("Bangumi related persons response is not an array.")
        } catch (failure: ProviderException) {
            throw failure
        } catch (failure: Throwable) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "Bangumi related persons response is not valid JSON.", failure)
        }
        return root.mapNotNull { element ->
            val person = element.asObject() ?: return@mapNotNull null
            val name = person.string("name").trim()
            if (name.isBlank()) return@mapNotNull null
            val typeLabel = when (person.int("type")) {
                1 -> "个人"
                2 -> "公司"
                3 -> "组合"
                else -> null
            }
            WorkCredit(
                name = name,
                relation = person.string("relation").trim(),
                careers = person.array("career").mapNotNull { it.stringOrNull()?.trim()?.takeIf(String::isNotEmpty) },
                personType = typeLabel,
            )
        }.distinctBy { "${it.name}|${it.relation}" }
    }

    fun parseSummary(element: JsonObject): WorkSummary? {
        val id = element.int("id") ?: return null
        if (element.int("type") != BANGUMI_ANIME_TYPE) return null
        val name = element.string("name").trim()
        val nameCn = element.string("name_cn").trim()
        val title = nameCn.ifBlank { name }
        if (title.isBlank()) return null
        val images = element.obj("images")
        val rating = element.obj("rating")
        val cover = listOf("large", "common", "medium", "small", "grid")
            .firstNotNullOfOrNull { key -> images?.string(key)?.takeIf(::isAllowedImageUrl) }
        return WorkSummary(
            id = ContentId("bangumi:anime:$id"),
            type = ContentType.ANIME,
            title = title,
            coverUrl = cover,
            releaseDate = element.string("date").trim().ifBlank { null },
            platform = element.string("platform").trim().ifBlank { null },
            score = rating?.double("score"),
            rank = rating?.int("rank"),
        )
    }

    fun parseObject(body: String): JsonObject = try {
        json.parseToJsonElement(body).jsonObject
    } catch (failure: Throwable) {
        throw ProviderException(ProviderException.Reason.INVALID_DATA, "Bangumi returned invalid JSON.", failure)
    }

    private fun isAllowedImageUrl(value: String): Boolean =
        value.startsWith("https://lain.bgm.tv/", ignoreCase = true)

    private fun invalid(message: String): ProviderException =
        ProviderException(ProviderException.Reason.INVALID_DATA, message)

    private fun JsonElement.asObject(): JsonObject? = this as? JsonObject
    private fun JsonElement?.stringOrNull(): String? =
        if (this is JsonNull) null else (this as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
    private fun JsonObject.string(key: String): String = this[key].stringOrNull().orEmpty()
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
}
