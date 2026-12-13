package com.copyacgn.data.provider.omofun

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.EpisodeLine
import com.copyacgn.domain.model.SeasonId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.ProviderException
import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document

/** Parser for OmoFun's module-card / module-play-list HTML, not the Sakura page template. */
internal object OmoFunHtmlParser {
    private val detailPath = Regex("^/vod/detail/(\\d+)\\.html$")
    private const val MAX_EPISODES = 5_000
    private const val SOURCE_ID = "omofun"
    private const val DEFAULT_BASE_URI = "https://omofun.in"

    fun parseSummaries(html: String, allowEmpty: Boolean = false, baseUri: String = DEFAULT_BASE_URI): List<WorkSummary> {
        if (html.isBlank() && allowEmpty) return emptyList()
        return parseDocument(html, baseUri) { document ->
            val cards = document.select(".module-card-item.module-item")
            val parsed = cards.mapNotNull { card ->
                val link = card.selectFirst(".module-card-item-title a[href], a[href*='/vod/detail/']")
                    ?: return@mapNotNull null
                val workId = detailPath.matchEntire(normalizePath(link.attr("href")))?.groupValues?.get(1)
                    ?: return@mapNotNull null
                val title = link.attr("title").trim().ifBlank { link.text().trim() }
                if (title.isBlank()) return@mapNotNull null
                val image = card.selectFirst("img")
                val rawCover = image?.let {
                    sequenceOf("data-original", "data-src", "data-lazy-src", "src")
                        .map(it::attr).map(String::trim).firstOrNull(String::isNotEmpty)
                }
                WorkSummary(
                    id = ContentId("$SOURCE_ID:anime:$workId"),
                    type = ContentType.ANIME,
                    title = title,
                    coverUrl = absoluteHttps(rawCover, baseUri),
                )
            }.distinctBy { it.id }
            if (parsed.isEmpty()) {
                if (!allowEmpty || !isRecognizedEmptySearch(document)) {
                    invalid("OmoFun 页面没有匹配到有效作品卡片，不能将未知页面当成空结果。")
                }
            }
            if (cards.isNotEmpty() && parsed.isEmpty()) invalid("OmoFun 卡片结构存在，但作品链接或标题无法识别。")
            parsed
        }
    }

    fun parseDetail(html: String, expectedWorkId: String, baseUri: String = DEFAULT_BASE_URI): WorkDetail =
        parseDocument(html, baseUri) { document ->
            requireValidId(expectedWorkId)
            val infoRoot = document.selectFirst(".module-info, .module-info-main, .module-info-box")
                ?: invalid("OmoFun 详情页缺少作品信息容器。")
            val title = sequenceOf(
                ".module-info-heading h1", ".module-info-heading", "h1",
            ).mapNotNull { selector -> infoRoot.selectFirst(selector)?.text()?.trim()?.takeIf(String::isNotBlank) }
                .firstOrNull().orEmpty()
            if (title.isBlank()) invalid("OmoFun 详情页缺少作品标题。")

            val coverElement = document.selectFirst(".module-info-pic img, .module-item-pic img, .module-info img")
            val cover = coverElement?.let {
                sequenceOf("data-original", "data-src", "data-lazy-src", "src")
                    .map(it::attr).map(String::trim).firstOrNull(String::isNotEmpty)
            }
            val metaItems = infoRoot.select(".module-info-item, .module-info-tag, .module-info-tag-link")
                .map { it.text().trim() }.filter(String::isNotBlank)
            val description = sequenceOf(
                ".module-info-introduction-content", ".module-info-content", ".module-info-introduction",
                ".module-info-desc", ".module-info-item-content",
            ).mapNotNull { document.selectFirst(it)?.text()?.trim()?.takeIf(String::isNotBlank) }
                .firstOrNull().orEmpty()
            val tags = document.select(".module-info-tag-link, .module-info-tag a")
                .map { it.text().trim() }.filter(String::isNotBlank).distinct().take(64)
            val statusText = (metaItems + infoRoot.text()).joinToString(" ")
            val authors = metaItems
                .filter { it.startsWith("导演") || it.startsWith("主演") }
                .flatMap { item -> item.substringAfter('：', item.substringAfter(':', "")).split('/', '、', ',', '，') }
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
            val summary = WorkSummary(
                id = ContentId("$SOURCE_ID:anime:$expectedWorkId"),
                type = ContentType.ANIME,
                title = title,
                authors = authors,
                coverUrl = absoluteHttps(cover, baseUri),
                releaseDate = Regex("20\\d{2}").find(statusText)?.value,
                platform = metaItems.firstOrNull { it.contains("类型") || it.contains("地区") },
            )

            // We only read anchor labels and container grouping. hrefs, scripts and player payloads are ignored.
            val listContainers = document.select(".module-play-list-content")
            if (listContainers.size > 64) invalid("OmoFun 分集分组数量超过当前安全上限。")
            val seasons = mutableListOf<EpisodeLine>()
            val episodes = mutableListOf<Episode>()
            listContainers.take(64).forEachIndexed { seasonIndex, container ->
                val links = container.select("a.module-play-list-link")
                val labels = links.map { it.text().trim() }.filter(String::isNotBlank)
                if (labels.size > MAX_EPISODES - episodes.size) invalid("OmoFun 分集数量超过当前安全上限。")
                if (labels.isNotEmpty()) {
                    val seasonId = SeasonId("$SOURCE_ID:$expectedWorkId:${seasonIndex + 1}")
                    val groupTitle = container.parent()?.selectFirst(".module-play-list-title, .module-play-list-name")
                        ?.text()?.trim().orEmpty().ifBlank { "线路 ${seasonIndex + 1}" }
                    seasons += EpisodeLine(seasonId, groupTitle, seasonIndex + 1)
                    labels.take(MAX_EPISODES - episodes.size).forEachIndexed { episodeIndex, label ->
                        episodes += Episode(
                            id = EpisodeId("$SOURCE_ID:$expectedWorkId:${seasonIndex + 1}:${episodeIndex + 1}"),
                            seasonId = seasonId,
                            title = label,
                            number = episodeIndex + 1,
                        )
                    }
                }
            }
            if (episodes.size >= MAX_EPISODES && listContainers.size > seasons.size) invalid("OmoFun 分集数量超过当前安全上限。")
            WorkDetail(
                summary = summary,
                description = description,
                tags = tags,
                status = mapStatus(statusText),
                structure = ContentStructure.Anime(seasons, episodes),
            )
        }

    private fun mapStatus(text: String): WorkStatus = when {
        text.contains("完结") || text.contains("已完结") -> WorkStatus.COMPLETED
        text.contains("连载") || text.contains("更新至") || text.contains("更新中") -> WorkStatus.ONGOING
        text.contains("停更") -> WorkStatus.HIATUS
        else -> WorkStatus.UNKNOWN
    }

    private fun isRecognizedEmptySearch(document: Document): Boolean {
        if (document.selectFirst(
                ".module-empty, .search-empty, .no-result, .no-results, .search-no-result, " +
                    ".empty-search, .module-empty-info, [data-empty-results]",
            ) != null
        ) return true
        val compactText = document.body()?.text().orEmpty().replace(Regex("\\s+"), "")
        val explicitMessages = listOf(
            "没有找到相关作品",
            "暂无搜索结果",
            "没有相关结果",
            "未找到相关内容",
            "没有搜索结果",
            "搜索结果为空",
            "没有找到您想要的结果",
            "未搜索到相关动漫",
            "暂无相关动漫",
            "很抱歉，未找到您搜索的内容",
            "抱歉，没有找到相关内容",
            "没有找到相关视频",
            "未搜索到相关视频",
            "暂无相关视频",
            "没有相关影片",
            "暂无相关数据",
            "没有找到相关数据",
            "未能搜索到相关内容",
            "没有搜到相关内容",
            "查无相关结果",
        )
        if (explicitMessages.any(compactText::contains)) return true
        val hasNoMatchPhrase = listOf(
            "没有找到与", "未找到与", "未能找到与", "没有匹配到", "未匹配到",
            "没有找到", "未找到", "未能找到", "未搜索到", "搜索不到", "没有搜到", "查无",
        ).any(compactText::contains)
        val hasSearchContext = listOf("相关", "符合条件", "搜索", "查询", "关键词")
            .any(compactText::contains)
        val hasContentContext = listOf("结果", "作品", "内容", "动漫", "视频", "影片", "数据")
            .any(compactText::contains)
        return hasNoMatchPhrase && hasSearchContext && hasContentContext
    }

    private fun normalizePath(href: String): String {
        val value = href.trim()
        return when {
            value.startsWith("https://", true) -> {
                val authorityAndPath = value.substringAfter("://")
                val host = authorityAndPath.substringBefore('/')
                if (!host.equals("omofun.in", ignoreCase = true) && !host.equals("www.omofun.in", ignoreCase = true)) ""
                else "/" + authorityAndPath.substringAfter('/', "").substringBefore('?').substringBefore('#')
            }
            value.startsWith("//") -> {
                val authorityAndPath = value.removePrefix("//")
                val host = authorityAndPath.substringBefore('/')
                if (!host.equals("omofun.in", ignoreCase = true) && !host.equals("www.omofun.in", ignoreCase = true)) ""
                else "/" + authorityAndPath.substringAfter('/', "").substringBefore('?').substringBefore('#')
            }
            value.startsWith("/") -> value.substringBefore('?').substringBefore('#')
            else -> value.substringBefore('?').substringBefore('#')
        }
    }

    private fun absoluteHttps(raw: String?, baseUri: String): String? {
        val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return null
        val absolute = when {
            value.startsWith("https://", true) -> value
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> baseUri.trimEnd('/') + value
            else -> return null
        }
        return absolute.takeIf { it.startsWith("https://") && it.length <= 2_048 }
    }

    private fun requireValidId(value: String) {
        if (value.isBlank() || value.length > 12 || value.any { !it.isDigit() }) invalid("OmoFun 作品 ID 无效。")
    }

    private fun <T> parseDocument(html: String, baseUri: String, block: (Document) -> T): T {
        if (html.isBlank() || html.length > 1_500_000) invalid("OmoFun 返回了空页面或超大 HTML。")
        return try {
            block(Ksoup.parse(html = html, baseUri = baseUri))
        } catch (failure: ProviderException) {
            throw failure
        } catch (failure: Throwable) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "OmoFun HTML 无法解析。", failure)
        }
    }

    private fun invalid(message: String): Nothing = throw ProviderException(ProviderException.Reason.INVALID_DATA, message)
}
