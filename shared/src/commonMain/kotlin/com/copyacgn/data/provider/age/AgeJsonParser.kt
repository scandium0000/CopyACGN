package com.copyacgn.data.provider.age

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.SeasonId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.data.provider.anime.DirectMediaSourceParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.ceil

/** Strict, bounded mapper for AGE's distinct home/catalog/search/detail JSON shapes. */
internal object AgeJsonParser {
    private const val MAX_ITEMS = 100
    private const val MAX_EPISODES = 5_000
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    fun parseCatalog(raw: String, pageSize: Int, pageNumber: Int): Page<WorkSummary> = parseRoot(raw) { root ->
        val videos = root.requiredArray("videos")
        val items = videos.mapNotNull { it.asObjectOrNull()?.let(::summary) }
        val total = root.int("total") ?: invalid("AGE 目录缺少 total。")
        val pages = ceil(total.coerceAtLeast(0).toDouble() / pageSize.coerceAtLeast(1)).toInt()
        if (videos.isNotEmpty() && items.isEmpty()) invalid("AGE 目录作品结构无法识别。")
        if (items.isEmpty() && total > 0) invalid("AGE 目录返回了总数，但没有可识别的作品记录。")
        Page(items.take(pageSize.coerceIn(1, MAX_ITEMS)), if (pageNumber < pages) (pageNumber + 1).toString() else null)
    }

    fun parseSearch(raw: String, pageSize: Int, pageNumber: Int): Page<WorkSummary> = parseRoot(raw) { root ->
        val data = when (val value = root["data"]) {
            is JsonObject -> value
            is JsonArray -> if (value.isEmpty()) return@parseRoot Page(emptyList())
                else invalid("AGE 搜索 data 数组包含无法识别的记录结构。")
            else -> invalid("AGE 搜索响应缺少 data。")
        }
        val videos = data.requiredArray("videos")
        val items = videos.mapNotNull { it.asObjectOrNull()?.let(::summary) }
        val totalPages = data.int("totalPage")
            ?: data.int("total_pages")
            ?: data.int("pages")
            ?: if ((data.int("total") ?: 0) == 0) 0 else ceil((data.int("total") ?: 0).toDouble() / pageSize).toInt()
        if (videos.isNotEmpty() && items.isEmpty()) invalid("AGE 搜索结果结构无法识别。")
        Page(items.take(pageSize.coerceIn(1, MAX_ITEMS)), if (pageNumber < totalPages) (pageNumber + 1).toString() else null)
    }

    fun parseDetail(raw: String, expectedWorkId: String): WorkDetail = parseRoot(raw) { root ->
        val video = root.obj("video") ?: invalid("AGE 详情响应缺少 video。")
        val id = video.string("id") ?: invalid("AGE 详情缺少作品 ID。")
        if (id != expectedWorkId) invalid("AGE 详情 ID 与请求 ID 不匹配。")
        val title = video.string("name")?.trim().orEmpty()
        if (title.isBlank()) invalid("AGE 详情缺少作品名称。")
        val cover = safeHttps(video.string("cover"))
        val tags = video.array("plot_arr").strings().ifEmpty { video.array("tags_arr").strings() }
            .ifEmpty { video.string("plot")?.split(' ')?.filter(String::isNotBlank).orEmpty() }
        val summary = WorkSummary(
            id = ContentId("age:anime:$expectedWorkId"),
            type = ContentType.ANIME,
            title = title,
            authors = listOfNotNull(video.string("writer"), video.string("company")).distinct(),
            coverUrl = cover,
            releaseDate = video.string("premiere") ?: video.string("year"),
            platform = video.string("type"),
            score = video.number("star"),
        )

        // The second element of each upstream pair is deliberately never read: it is a player token/address.
        val playlistObject = video.obj("playlists") ?: JsonObject(emptyMap())
        if (playlistObject.size > 64) invalid("AGE 分集分组数量超过当前安全上限。")
        val seasons = mutableListOf<EpisodeLine>()
        val episodes = mutableListOf<Episode>()
        playlistObject.entries.take(64).forEachIndexed { seasonIndex, (rawLineKey, rawEntries) ->
            val entries = rawEntries as? JsonArray ?: return@forEachIndexed
            val seasonId = SeasonId("age:$expectedWorkId:${seasonIndex + 1}")
            val providerKey = rawLineKey.trim().takeIf(String::isNotBlank)
            // AGE commonly uses opaque playlist keys such as `bfzym3u8`.
            // Keep those keys for traceability, but do not expose them as UI labels.
            val readableLineName = providerKey?.takeIf { key ->
                key.any { it.code > 127 } || key.contains("线路") || key.contains("路线")
            }
            val lineTitle = readableLineName ?: "线路 ${seasonIndex + 1}"
            val labels = entries.mapNotNull { entry ->
                val pair = entry as? JsonArray ?: return@mapNotNull null
                pair.firstOrNull()?.asString()?.trim()?.takeIf(String::isNotBlank)
            }
            if (labels.size > MAX_EPISODES - episodes.size) invalid("AGE 分集数量超过当前安全上限。")
            if (labels.isNotEmpty()) {
                seasons += EpisodeLine(
                    id = seasonId,
                    title = lineTitle,
                    number = seasonIndex + 1,
                    providerKey = providerKey,
                )
                labels.take(MAX_EPISODES - episodes.size).forEachIndexed { episodeIndex, label ->
                    episodes += Episode(
                        id = EpisodeId("age:$expectedWorkId:${seasonIndex + 1}:${episodeIndex + 1}"),
                        seasonId = seasonId,
                        title = label,
                        number = episodeIndex + 1,
                    )
                }
            }
        }
        if (episodes.size >= MAX_EPISODES && playlistObject.size > seasons.size) invalid("AGE 分集数量超过当前安全上限。")
        WorkDetail(
            summary = summary,
            description = video.string("intro_clean") ?: video.string("intro").orEmpty(),
            tags = tags.distinct().take(64),
            status = mapStatus(video.string("status")),
            structure = ContentStructure.Anime(seasons = seasons, episodes = episodes),
        )
    }

    fun parsePlayback(
        raw: String,
        expectedWorkId: String,
        lineNumber: Int,
        episodeNumber: Int,
    ): PlaybackSource = parseRoot(raw) { root ->
        val video = root.obj("video") ?: invalid("AGE 播放响应缺少 video。")
        val actualId = video.string("id") ?: invalid("AGE 播放响应缺少作品 ID。")
        if (actualId != expectedWorkId) invalid("AGE 播放响应的作品 ID 与请求不匹配。")
        if (lineNumber !in 1..64 || episodeNumber !in 1..MAX_EPISODES) {
            invalid("AGE 播放线路或集数索引超出当前上限。")
        }

        val playlists = video.obj("playlists") ?: invalid("AGE 播放响应没有可用播放列表。")
        val line = playlists.entries.toList().getOrNull(lineNumber - 1)?.value as? JsonArray
            ?: invalid("AGE 对应播放线路不存在。")
        val validPairs = line.mapNotNull { it as? JsonArray }
            .filter { pair -> pair.firstOrNull()?.asString()?.isNotBlank() == true }
        val pair = validPairs.getOrNull(episodeNumber - 1)
            ?: invalid("AGE 对应分集不存在。")
        val rawUri = pair.getOrNull(1)?.asString()?.trim().orEmpty()
        if (!rawUri.startsWith("https://", ignoreCase = true)) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "AGE 当前线路没有公开提供可直接访问的 HTTPS 媒体地址；不会解码不透明播放标识。",
                allowEndpointFailover = false,
            )
        }
        DirectMediaSourceParser.fromDirectUri(
            rawUri = rawUri,
            baseUrl = AgeProvider.MOBILE_SITE_ORIGIN,
            referer = AgeProvider.MOBILE_SITE_ORIGIN + "/",
            displayName = "AGE 公开播放线路 $lineNumber",
        )
    }

    private fun summary(item: JsonObject): WorkSummary? {
        val id = item.string("id") ?: item.string("AID") ?: return null
        if (id.isBlank() || id.length > 12 || id.any { !it.isDigit() }) return null
        val title = item.string("name") ?: item.string("Title") ?: return null
        if (title.isBlank()) return null
        return WorkSummary(
            id = ContentId("age:anime:$id"),
            type = ContentType.ANIME,
            title = title.trim(),
            coverUrl = safeHttps(item.string("cover") ?: item.string("PicSmall") ?: item.string("PicUrl")),
            releaseDate = item.string("premiere") ?: item.string("time"),
            platform = item.string("type"),
            score = item.number("star"),
        )
    }

    private fun mapStatus(raw: String?): WorkStatus = when (raw?.trim()) {
        "连载", "更新中", "未播放" -> WorkStatus.ONGOING
        "完结", "已完结" -> WorkStatus.COMPLETED
        "停更" -> WorkStatus.HIATUS
        else -> WorkStatus.UNKNOWN
    }

    private fun <T> parseRoot(raw: String, block: (JsonObject) -> T): T {
        if (raw.isBlank() || raw.length > 4_000_000) invalid("AGE 返回了空响应或超大响应。")
        return try {
            val root = json.parseToJsonElement(raw) as? JsonObject ?: invalid("AGE 响应根节点不是 JSON 对象。")
            block(root)
        } catch (failure: ProviderException) {
            throw failure
        } catch (failure: Throwable) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "AGE JSON 结构无法解析。", failure)
        }
    }

    private fun JsonObject.string(key: String): String? = this[key]?.asString()
    private fun JsonObject.int(key: String): Int? = this[key]?.asString()?.toIntOrNull()
    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
    private fun JsonObject.requiredArray(key: String): JsonArray =
        this[key] as? JsonArray ?: invalid("AGE 响应缺少有效的 $key 数组。")
    private fun JsonElement.asString(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonArray.strings(): List<String> = mapNotNull { it.asString()?.trim()?.takeIf(String::isNotBlank) }
    private fun safeHttps(value: String?): String? = value?.trim()?.takeIf { it.startsWith("https://") && it.length <= 2_048 }
    private fun invalid(message: String): Nothing = throw ProviderException(ProviderException.Reason.INVALID_DATA, message)
}
