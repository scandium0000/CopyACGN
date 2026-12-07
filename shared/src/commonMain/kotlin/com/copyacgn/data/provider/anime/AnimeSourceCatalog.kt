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

    /**
     * Metadata adapters registered by the app. The five newly added web sources
     * currently use the same Sakura-layout HTML adapter; their live DOM contracts
     * are not asserted by these registrations.
     */
    val selectableSources: List<AnimeSourceOption> = listOf(
        AnimeSourceOption(
            id = YINGHUA_ID,
            displayName = "樱花动漫",
            endpointLabel = "yinghuadongman.org.cn",
            description = "公开网页目录、搜索、作品详情和分集结构；不提取播放地址。",
        ),
        AnimeSourceOption(
            id = AGE_ID,
            displayName = "AGE 动漫",
            endpointLabel = "agedm.io",
            description = "已注册；先复用樱花 HTML 目录模板，实际页面结构兼容性仍待运行验证；仅读取作品元数据和分集名称。",
        ),
        AnimeSourceOption(
            id = GUGUFAN_ID,
            displayName = "咕咕番",
            endpointLabel = "gugu.fan",
            description = "已注册；先复用樱花 HTML 目录模板，实际页面结构兼容性仍待运行验证；仅读取作品元数据和分集名称。",
        ),
        AnimeSourceOption(
            id = DILIDILI_ID,
            displayName = "嘀哩嘀哩",
            endpointLabel = "dilidili.io",
            description = "已注册；先复用樱花 HTML 目录模板，实际页面结构兼容性仍待运行验证；仅读取作品元数据和分集名称。",
        ),
        AnimeSourceOption(
            id = CRCEF_ID,
            displayName = "CRCEF",
            endpointLabel = "crcef.com.cn",
            description = "已注册；站点展示名暂以域名缩写标识，先复用樱花 HTML 目录模板，实际页面结构兼容性仍待运行验证。",
        ),
        AnimeSourceOption(
            id = OMOFUN_ID,
            displayName = "OmoFun",
            endpointLabel = "omofun.in",
            description = "已注册；先复用樱花 HTML 目录模板，实际页面结构兼容性仍待运行验证；仅读取作品元数据和分集名称。",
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
