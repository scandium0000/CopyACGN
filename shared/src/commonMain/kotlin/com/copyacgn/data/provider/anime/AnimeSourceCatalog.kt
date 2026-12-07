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
 * sources with a dedicated, tested adapter appear in [selectableSources].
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
    const val DEFAULT_SOURCE_ID = YINGHUA_ID

    /** Active metadata adapters. Neither adapter provides video playback. */
    val selectableSources: List<AnimeSourceOption> = listOf(
        AnimeSourceOption(
            id = YINGHUA_ID,
            displayName = "樱花动漫",
            endpointLabel = "yinghuadongman.org.cn",
            description = "公开网页目录、搜索、作品详情和分集结构；不提取播放地址。",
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

    /** Sites recorded in the source-planning inventory, separate from CopyManga mirrors. */
    val candidates: List<AnimeSourceCandidate> = listOf(
        AnimeSourceCandidate(
            id = "age",
            displayName = "AGE 动漫",
            domains = listOf("agedm.io", "agedm.vip"),
            status = "待适配／域名复核",
            detail = "agedm.io 与 agedm.vip 是此前记录的候选入口；需要重新核对当前官方域名、页面结构和服务条款。",
        ),
        AnimeSourceCandidate(
            id = "cycity",
            displayName = "次元城",
            domains = listOf("cycity.pro"),
            status = "待适配",
            detail = "尚无 CopyACGN 专用目录解析器、分页测试或来源政策审查。",
        ),
        AnimeSourceCandidate(
            id = "gugufan",
            displayName = "咕咕番",
            domains = listOf("gugu3.com", "gugufan.org"),
            status = "迁移／待核验",
            detail = "此前记录的入口需要重新核对迁移后的官方域名、站点身份和页面结构。",
        ),
        AnimeSourceCandidate(
            id = "dilidili",
            displayName = "嘀哩嘀哩",
            domains = listOf("dilidili.io"),
            status = "改版／待适配",
            detail = "此前记录的站点处于改版阶段；需要重新验证目录结构与访问约束。",
        ),
        AnimeSourceCandidate(
            id = "windmill",
            displayName = "风车动漫",
            domains = listOf("fcbbcc.com"),
            status = "待核验",
            detail = "保留此前记录的候选域名，尚未确认其与目标站点的稳定对应关系。",
        ),
        AnimeSourceCandidate(
            id = "mx",
            displayName = "MX 动漫",
            domains = listOf("mmxdm.cn"),
            status = "待核验",
            detail = "需要核对站点身份、服务条款和页面结构后再开发专属适配器。",
        ),
        AnimeSourceCandidate(
            id = "omofun",
            displayName = "OmoFun",
            domains = listOf("omofun.in"),
            status = "待核验",
            detail = "不能仅凭可访问性推定官方归属或内容使用授权。",
        ),
        AnimeSourceCandidate(
            id = "anime1",
            displayName = "Anime1",
            domains = listOf("anime1.me"),
            status = "待适配／待审查",
            detail = "仍需独立核对网页结构、内容范围和服务条款后再接入。",
        ),
    )

    /** Reference project only; it is not itself an anime content endpoint. */
    const val REFERENCE_PROJECT = "percyhzy/websiteAnime"

    fun availableSources(availableIds: Set<String>): List<AnimeSourceOption> =
        selectableSources.filter { it.id in availableIds }
}
