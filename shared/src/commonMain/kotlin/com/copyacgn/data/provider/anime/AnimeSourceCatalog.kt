package com.copyacgn.data.provider.anime

/** A metadata adapter that is actually wired into CopyACGN's built-in provider. */
data class AnimeSourceOption(
    val id: String,
    val displayName: String,
    val endpointLabel: String,
    val description: String,
)

/**
 * Candidate anime source inventory gathered from the project's earlier planning.
 * These websites are independent providers, not interchangeable mirrors. Only
 * sources with a registered adapter appear in [selectableSources].
 */
data class AnimeSourceCandidate(
    val id: String,
    val displayName: String,
    val domains: List<String>,
    val status: String,
    val detail: String,
)

object AnimeSourceCatalog {
    const val YINGHUA_ID = "yinghua"
    const val BANGUMI_ID = "bangumi"
    const val AGE_ID = "age"
    const val GUGUFAN_ID = "gugufan"
    const val DILIDILI_ID = "dilidili"
    const val CRCEF_ID = "crcef"
    const val OMOFUN_ID = "omofun"
    const val DEFAULT_SOURCE_ID = YINGHUA_ID

    /** Only independently implemented adapters are exposed when registered by the app. */
    val selectableSources: List<AnimeSourceOption> = listOf(
        AnimeSourceOption(
            id = YINGHUA_ID,
            displayName = "樱花动漫",
            endpointLabel = "yinghuadongman.org.cn",
            description = "独立 HTML 目录与播放页解析器；媒体地址仅接受页面明确声明的 HTTPS video/source。",
        ),
        AnimeSourceOption(
            id = AGE_ID,
            displayName = "AGE 动漫",
            endpointLabel = "m.agedm.io · api.agedm.io",
            description = "移动站前端 + 独立 JSON API；读取目录、搜索、详情与分集，并支持直接 HTTPS 播放字段。",
        ),
        AnimeSourceOption(
            id = OMOFUN_ID,
            displayName = "OmoFun",
            endpointLabel = "omofun.in",
            description = "独立 MacCMS HTML 解析器；媒体地址仅接受播放页明确声明的 HTTPS video/source。",
        ),
        AnimeSourceOption(
            id = BANGUMI_ID,
            displayName = "Bangumi",
            endpointLabel = "api.bgm.tv",
            description = "公开动漫元数据 API；支持条目搜索与标签筛选，不提供视频播放。",
        ),
    )

    const val CURRENT_IN_APP_SOURCE_NAME = "樱花动漫"
    const val CURRENT_IN_APP_SOURCE_DOMAIN = "yinghuadongman.org.cn"

    /** Sites not yet registered as selectable adapters. */
    val candidates: List<AnimeSourceCandidate> = listOf(
        AnimeSourceCandidate(
            id = GUGUFAN_ID,
            displayName = "咕咕番",
            domains = listOf("gugu.fan"),
            status = "待独立适配",
            detail = "已停用临时 Sakura 模板复用；需要独立确认页面结构和分页契约。",
        ),
        AnimeSourceCandidate(
            id = DILIDILI_ID,
            displayName = "嘀哩嘀哩",
            domains = listOf("dilidili.io"),
            status = "待独立适配",
            detail = "已停用临时 Sakura 模板复用；需要重新验证目录结构与访问约束。",
        ),
        AnimeSourceCandidate(
            id = CRCEF_ID,
            displayName = "CRCEF",
            domains = listOf("crcef.com.cn"),
            status = "待独立适配",
            detail = "已停用临时 Sakura 模板复用；需要独立确认站点身份和页面契约。",
        ),
        AnimeSourceCandidate(
            id = "cycity",
            displayName = "次元城",
            domains = listOf("cycity.pro"),
            status = "待适配",
            detail = "尚未注册 CopyACGN 专用目录适配器。",
        ),
        AnimeSourceCandidate(
            id = "windmill",
            displayName = "风车动漫",
            domains = listOf("fcbbcc.com"),
            status = "待核验",
            detail = "保留此前记录的候选域名，尚未注册专用目录适配器。",
        ),
        AnimeSourceCandidate(
            id = "mx",
            displayName = "MX 动漫",
            domains = listOf("mmxdm.cn"),
            status = "待适配",
            detail = "尚未注册 CopyACGN 专用目录适配器。",
        ),
        AnimeSourceCandidate(
            id = "anime1",
            displayName = "Anime1",
            domains = listOf("anime1.me"),
            status = "待适配",
            detail = "尚未注册 CopyACGN 专用目录适配器。",
        ),
    )

    /** Reference project only; it is not itself an anime content endpoint. */
    const val REFERENCE_PROJECT = "percyhzy/websiteAnime"

    fun availableSources(availableIds: Set<String>): List<AnimeSourceOption> =
        selectableSources.filter { it.id in availableIds }
}
