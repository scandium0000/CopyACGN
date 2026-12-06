package com.copyacgn.data.provider.yinghua

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.Season
import com.copyacgn.domain.model.SeasonId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.ProviderException
import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document

/** Parses only public catalog metadata. Scripts, players and media URLs are intentionally ignored. */
internal object YinghuaHtmlParser {
    private val workPath = Regex("^/p/(\\d+)/?$")
    private val episodePath = Regex("^/v/(\\d+)-(\\d+)-(\\d+)/?$")
    private const val MAX_EPISODES = 5_000

    fun parseSummaries(html: String, allowEmpty: Boolean = false): List<WorkSummary> = parse(html) { document ->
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
                id = workId(workId),
                type = ContentType.ANIME,
                title = title,
                coverUrl = safeRemoteUrl(cover.orEmpty()),
            )
        }.distinctBy { it.id }
        if (items.isEmpty() && !allowEmpty) invalid("樱花动漫目录缺少可识别的作品卡片。")
        if (cards.isNotEmpty() && items.isEmpty()) invalid("樱花动漫目录结构已变化，未解析出有效作品。")
        items
    }

    fun parseDetail(html: String, expectedWorkId: String): WorkDetail = parse(html) { document ->
        requireNumericId(expectedWorkId)
        val info = document.selectFirst(".video_info")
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
        if (title.isBlank()) invalid("樱花动漫详情缺少作品名称。")

        val infoText = info?.text().orEmpty().replace('：', ':')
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
            id = workId(expectedWorkId),
            type = ContentType.ANIME,
            title = title,
            authors = authors,
            coverUrl = safeRemoteUrl(image?.attr("src").orEmpty()),
        )

        val episodeLinks = document.select("#video_list_li a[href^=\"/v/\"], .video_list_li a[href^=\"/v/\"]")
        val parsed = episodeLinks.mapNotNull { link ->
            val match = episodePath.matchEntire(link.attr("href").trim()) ?: return@mapNotNull null
            val (workId, line, number) = match.destructured
            if (workId != expectedWorkId) return@mapNotNull null
            val episodeNumber = number.toIntOrNull() ?: return@mapNotNull null
            val lineNumber = line.toIntOrNull() ?: return@mapNotNull null
            lineNumber to Episode(
                id = EpisodeId("yinghua:$expectedWorkId:$lineNumber:$episodeNumber"),
                seasonId = SeasonId("yinghua:$expectedWorkId:$lineNumber"),
                title = link.text().trim().ifBlank { "第 $episodeNumber 集" },
                number = episodeNumber,
            )
        }.distinctBy { it.second.id }.sortedWith(compareBy({ it.first }, { it.second.number }, { it.second.id.value }))
        if (episodeLinks.isNotEmpty() && parsed.isEmpty()) invalid("樱花动漫剧集链接结构已变化。")
        if (parsed.size > MAX_EPISODES) invalid("樱花动漫剧集数量超过当前安全上限。")
        val seasons = parsed.map { it.first }.distinct().map { line ->
            Season(
                id = SeasonId("yinghua:$expectedWorkId:$line"),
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

    private fun metadataValue(text: String, label: String, following: List<String>): String {
        val start = text.indexOf(label)
        if (start < 0) return ""
        val value = text.substring(start + label.length)
        val end = following.mapNotNull { next -> value.indexOf(next).takeIf { it >= 0 } }.minOrNull() ?: value.length
        return value.substring(0, end).trim()
    }

    private fun workId(value: String): ContentId {
        requireNumericId(value)
        return ContentId("yinghua:anime:$value")
    }

    private fun requireNumericId(value: String) {
        if (value.isEmpty() || value.length > 10 || value.any { !it.isDigit() }) {
            throw ProviderException(ProviderException.Reason.NOT_FOUND, "樱花动漫作品 ID 无效。")
        }
    }

    private fun safeRemoteUrl(raw: String): String? = raw.trim().takeIf { it.startsWith("https://") }

    private fun invalid(message: String): Nothing = throw ProviderException(ProviderException.Reason.INVALID_DATA, message)

    private fun <T> parse(html: String, block: (Document) -> T): T {
        if (html.isBlank()) invalid("樱花动漫返回了空页面。")
        return try {
            block(Ksoup.parse(html = html, baseUri = "https://yinghuadongman.org.cn"))
        } catch (failure: ProviderException) {
            throw failure
        } catch (failure: Throwable) {
            throw ProviderException(ProviderException.Reason.INVALID_DATA, "樱花动漫 HTML 无法解析。", failure)
        }
    }
}
