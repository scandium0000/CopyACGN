package com.copyacgn.data.provider.yinghua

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

/** Parses public catalog metadata only. Scripts, players and media URLs are intentionally ignored. */
internal object YinghuaHtmlParser {
    private val workPath = Regex("^/p/(\\d+)/?$")
    private val episodePath = Regex("^/v/(\\d+)-(\\d+)-(\\d+)/?$")
    private const val MAX_EPISODES = 5_000
    private const val DEFAULT_SOURCE_ID = "yinghua"
    private const val DEFAULT_SOURCE_NAME = "樱花动漫"
    private const val DEFAULT_BASE_URI = "https://yinghuadongman.org.cn"

    fun parseSummaries(
        html: String,
        allowEmpty: Boolean = false,
        sourceId: String = DEFAULT_SOURCE_ID,
        sourceName: String = DEFAULT_SOURCE_NAME,
        baseUri: String = DEFAULT_BASE_URI,
    ): List<WorkSummary> {
        if (html.isBlank() && allowEmpty) return emptyList()
        return parse(html, sourceName, baseUri) { document ->
        val cards = document.select("article.u-movie")
        val items = cards.mapNotNull { card ->
            val link = card.selectFirst("a[href^=\"/p/\"]") ?: return@mapNotNull null
            val workId = workPath.matchEntire(link.attr("href").trim())?.groupValues?.get(1)
                ?: return@mapNotNull null
            val title = link.attr("title").trim().ifBlank {
                link.selectFirst("h2")?.text()?.trim().orEmpty()
            }
            if (title.isBlank()) return@mapNotNull null
            val image = card.selectFirst("img")
            val cover = image?.let {
                sequenceOf("data-original", "data-src", "src")
                    .map(it::attr)
                    .map(String::trim)
                    .firstOrNull(String::isNotEmpty)
            }
            WorkSummary(
                id = contentIdForWork(sourceId, workId),
                type = ContentType.ANIME,
                title = title,
                coverUrl = safeRemoteUrl(cover.orEmpty()),
            )
        }.distinctBy { it.id }
        if (items.isEmpty()) {
            if (!allowEmpty) invalid("$sourceName 目录缺少可识别的作品卡片。")
            if (!isRecognizedEmptySearch(document)) {
                invalid("$sourceName 搜索页面结构无法识别，不能确认这是正常的空搜索结果。")
            }
        }
        if (cards.isNotEmpty() && items.isEmpty()) {
            invalid("$sourceName 目录结构与当前樱花模板不兼容，未解析出有效作品。")
        }
        items
        }
    }

    fun parseDetail(
        html: String,
        expectedWorkId: String,
        sourceId: String = DEFAULT_SOURCE_ID,
        sourceName: String = DEFAULT_SOURCE_NAME,
        baseUri: String = DEFAULT_BASE_URI,
    ): WorkDetail = parse(html, sourceName, baseUri) { document ->
        requireNumericId(expectedWorkId, sourceName)
        val info = document.selectFirst(".video_info")
            ?: invalid("$sourceName 详情页缺少樱花模板的作品信息区域。")
        val heading = document.selectFirst("h1.article-title")?.text().orEmpty()
        val rawNamedTitle = info?.selectFirst("h4")?.text().orEmpty().replace("名称：", "名称:")
        val namedTitle = rawNamedTitle.substringAfter("名称:", rawNamedTitle)
            .trim()
            .removePrefix("【")
            .removeSuffix("】")
            .trim()
        val title = namedTitle.ifBlank {
            heading.trim().removeSuffix("在线观看").trim()
        }
        if (title.isBlank()) invalid("$sourceName 详情缺少作品名称。")
        if (document.selectFirst(".video_box, .article-content") == null) {
            invalid("$sourceName 详情页缺少预期的作品内容容器。")
        }

        val infoText = info.text().replace('：', ':')
        val authors = metadataValue(infoText, "主演:", listOf("类型:", "国家/地区:", "语言:", "首播:", "评分:"))
            .split('/', '、', ',', '，')
            .map(String::trim)
            .filter { it.isNotBlank() && it != "演员" }
        val tags = listOf(
            metadataValue(infoText, "类型:", listOf("国家/地区:", "语言:", "首播:", "评分:")),
            metadataValue(infoText, "国家/地区:", listOf("语言:", "首播:", "评分:")),
            metadataValue(infoText, "语言:", listOf("首播:", "评分:")),
        ).filter(String::isNotBlank).distinct()
        val image = document.selectFirst(".video_img img")
        val summary = WorkSummary(
            id = contentIdForWork(sourceId, expectedWorkId),
            type = ContentType.ANIME,
            title = title,
            authors = authors,
            coverUrl = safeRemoteUrl(image?.attr("src").orEmpty()),
        )

        // Preserve the exact same-site episode href. Playback resolution uses this provider-declared path.
        val episodeLinks = document.select("#video_list_li a[href], .video_list_li a[href]")
        val parsed = episodeLinks.mapNotNull { link ->
            val providerPath = normalizeEpisodeHref(link.attr("href"), baseUri) ?: return@mapNotNull null
            val match = episodePath.matchEntire(providerPath.substringBefore('?')) ?: return@mapNotNull null
            val (workId, line, number) = match.destructured
            if (workId != expectedWorkId) return@mapNotNull null
            val episodeNumber = number.toIntOrNull() ?: return@mapNotNull null
            val lineNumber = line.toIntOrNull() ?: return@mapNotNull null
            lineNumber to Episode(
                id = EpisodeId("$sourceId:$expectedWorkId:$lineNumber:$episodeNumber"),
                seasonId = SeasonId("$sourceId:$expectedWorkId:$lineNumber"),
                title = link.text().trim().ifBlank { "第 $episodeNumber 集" },
                number = episodeNumber,
                providerPath = providerPath,
            )
        }.distinctBy { it.second.id }.sortedWith(compareBy({ it.first }, { it.second.number }, { it.second.id.value }))
        if (episodeLinks.isNotEmpty() && parsed.isEmpty()) invalid("$sourceName 分集链接结构与当前樱花模板不兼容。")
        if (parsed.size > MAX_EPISODES) invalid("$sourceName 分集数量超过当前安全上限。")
        val seasons = parsed.map { it.first }.distinct().map { line ->
            EpisodeLine(
                id = SeasonId("$sourceId:$expectedWorkId:$line"),
                title = "播放线路 $line",
                number = line,
            )
        }
        WorkDetail(
            summary = summary,
            description = document.selectFirst("p.jianjie")?.text()?.trim().orEmpty(),
            tags = tags,
            status = WorkStatus.UNKNOWN,
            structure = ContentStructure.Anime(seasons = seasons, episodes = parsed.map { it.second }),
        )
    }

    /** Empty search results are accepted only when the page exposes a known empty-state marker. */
    private fun isRecognizedEmptySearch(document: Document): Boolean {
        if (document.selectFirst(
                ".search-null, .search-empty, .no-result, .no-results, .empty-result, " +
                    "#search-empty, [data-empty-results]",
            ) != null
        ) return true

        val visibleText = document.body()?.text().orEmpty()
        val compactText = visibleText.replace(Regex("\\s+"), "")
        val explicitMessages = listOf(
            "没有找到相关作品",
            "未找到相关作品",
            "没有搜索到相关内容",
            "暂无搜索结果",
            "没有相关结果",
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

    /** Accept relative or absolute hrefs only when they remain on the configured Sakura origin. */
    private fun normalizeEpisodeHref(raw: String, baseUri: String): String? {
        val value = raw.trim().substringBefore('#')
        if (value.isBlank() || value.any { it.isWhitespace() || it.code < 0x20 }) return null
        val baseAuthority = baseUri.substringAfter("://").substringBefore('/').lowercase()
        val path = when {
            value.startsWith("/") && !value.startsWith("//") -> value
            value.startsWith("//") -> {
                val authority = value.removePrefix("//").substringBefore('/').lowercase()
                if (authority != baseAuthority) return null
                "/" + value.removePrefix("//").substringAfter('/', "")
            }
            value.startsWith("https://", ignoreCase = true) -> {
                val authority = value.substringAfter("://").substringBefore('/').lowercase()
                if (authority != baseAuthority) return null
                "/" + value.substringAfter("://").substringAfter('/', "")
            }
            else -> return null
        }
        return path.takeIf { episodePath.matches(it.substringBefore('?')) }?.substringBefore('?')
    }

    private fun metadataValue(text: String, label: String, following: List<String>): String {
        val start = text.indexOf(label)
        if (start < 0) return ""
        val value = text.substring(start + label.length)
        val end = following.mapNotNull { next -> value.indexOf(next).takeIf { it >= 0 } }.minOrNull() ?: value.length
        return value.substring(0, end).trim()
    }

    private fun contentIdForWork(sourceId: String, value: String): ContentId {
        requireNumericId(value, sourceId)
        return ContentId("$sourceId:anime:$value")
    }

    private fun requireNumericId(value: String, sourceName: String) {
        if (value.isEmpty() || value.length > 10 || value.any { !it.isDigit() }) {
            throw ProviderException(ProviderException.Reason.NOT_FOUND, "$sourceName 作品 ID 无效。")
        }
    }

    private fun safeRemoteUrl(raw: String): String? = raw.trim().takeIf { it.startsWith("https://") }

    private fun invalid(message: String): Nothing = throw ProviderException(ProviderException.Reason.INVALID_DATA, message)

    private fun <T> parse(html: String, sourceName: String, baseUri: String, block: (Document) -> T): T {
        if (html.isBlank()) invalid("$sourceName 返回了空页面。")
        return try {
            block(Ksoup.parse(html = html, baseUri = baseUri))
        } catch (failure: ProviderException) {
            throw failure
        } catch (failure: Throwable) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "$sourceName HTML 无法解析。", failure)
        }
    }
}
