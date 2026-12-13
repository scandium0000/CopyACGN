// Modified by CopyACGN V1-A (2026-12-09): add the Android local-video host callback.
package com.copyacgn

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.copyacgn.data.network.ProviderNetworkProbe
import com.copyacgn.data.provider.BuiltInProvider
import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.provider.bangumi.BangumiProvider
import com.copyacgn.data.repository.InMemoryProviderNetworkSettingsRepository
import com.copyacgn.data.repository.SettingsLibraryRepository
import com.copyacgn.data.repository.SettingsBrowseHistoryRepository
import com.copyacgn.data.repository.SettingsProgressRepository
import com.copyacgn.data.repository.SettingsReaderPreferencesRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.model.DownloadPlan
import com.copyacgn.domain.model.DownloadPlanFactory
import com.copyacgn.domain.model.DetailDownloadSelection
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.DownloadFormat
import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.repository.ReadingContentRepository
import com.copyacgn.domain.repository.LibraryRepository
import com.copyacgn.domain.repository.BrowseHistoryRepository
import com.copyacgn.domain.repository.ProgressRepository
import com.copyacgn.domain.repository.DownloadTaskRepository
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.playback.AnimePlaybackAttempt
import com.copyacgn.domain.playback.AnimePlaybackCoordinator
import com.copyacgn.domain.playback.AnimePlaybackResolution
import com.copyacgn.domain.playback.AnimePlaybackTarget
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.screens.AboutScreen
import com.copyacgn.ui.screens.AppearanceSettingsScreen
import com.copyacgn.ui.screens.CategoryScreen
import com.copyacgn.ui.screens.CollectionContent
import com.copyacgn.ui.screens.DataSourceManagementScreen
import com.copyacgn.ui.screens.DetailScreen
import com.copyacgn.ui.screens.createEpisodePlaybackCoordinator
import com.copyacgn.ui.screens.HomeMoreScreen
import com.copyacgn.ui.screens.HomeScreen
import com.copyacgn.ui.screens.LibraryScreen
import com.copyacgn.ui.screens.NetworkToolboxScreen
import com.copyacgn.ui.screens.ProfileScreen
import com.copyacgn.ui.screens.SearchScreen
import com.copyacgn.ui.screens.ReaderScreen
import com.copyacgn.ui.reader.LocalGlobalTraditionalToSimplified
import com.copyacgn.ui.reader.displaySourceText
import com.copyacgn.ui.state.AppController
import com.copyacgn.ui.state.AppDestination
import com.copyacgn.ui.state.AppTab
import com.copyacgn.ui.state.AppUiState
import com.copyacgn.ui.state.CategoryController
import com.copyacgn.ui.state.CategoryUiState
import com.copyacgn.ui.state.HomeController
import com.copyacgn.ui.state.HomeUiState
import com.copyacgn.ui.state.NetworkToolboxController
import com.copyacgn.ui.state.SearchController
import com.copyacgn.ui.theme.CopyAcgnTheme
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.serialization.Serializable
import com.russhwolf.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Top-level destinations are independent navigation entries, following Copycopy's root structure. */
@Serializable data object HomeRoute
@Serializable data object CategoryRoute
@Serializable data object RankRoute
@Serializable data object LibraryRoute
@Serializable data object ProfileRoute
@Serializable data object SearchRoute
@Serializable data class DetailRoute(val contentId: String)
@Serializable data class ReaderRoute(
    val contentId: String,
    val contentType: String,
    val sectionId: String,
    val title: String,
)
@Serializable data object NetworkToolboxRoute
@Serializable data class HomeMoreRoute(val contentType: String)
@Serializable data object DataSourceManagementRoute
@Serializable data object AppearanceSettingsRoute
@Serializable data object AboutRoute

@OptIn(ExperimentalTime::class)
@Composable
fun App(
    onOpenLocalVideos: (() -> Unit)? = null,
    onOpenDownloads: (() -> Unit)? = null,
    onPlayOnlineVideo: ((AnimePlaybackCoordinator, AnimePlaybackAttempt, String, ContentStructure.Anime, List<AnimePlaybackTarget>, suspend (com.copyacgn.domain.model.PlaybackRequest) -> com.copyacgn.domain.model.PlaybackSource) -> Unit)? = null,
    onQueueDownloadPlans: ((List<DownloadPlan>) -> Unit)? = null,
    onOpenDownloadedFile: ((String) -> Boolean)? = null,
    libraryRepositoryOverride: LibraryRepository? = null,
    browseHistoryRepositoryOverride: BrowseHistoryRepository? = null,
    progressRepositoryOverride: ProgressRepository? = null,
    downloadTaskRepositoryOverride: DownloadTaskRepository? = null,
) {
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val localSettings = remember { Settings() }
    val libraryRepository = remember(localSettings, libraryRepositoryOverride) {
        libraryRepositoryOverride ?: SettingsLibraryRepository(localSettings)
    }
    val browseHistoryRepository = remember(localSettings, browseHistoryRepositoryOverride) {
        browseHistoryRepositoryOverride ?: SettingsBrowseHistoryRepository(localSettings)
    }
    val progressRepository = remember(localSettings, progressRepositoryOverride) {
        progressRepositoryOverride ?: SettingsProgressRepository(localSettings)
    }
    val readerPreferencesRepository = remember(localSettings) { SettingsReaderPreferencesRepository(localSettings) }

    val networkSettingsRepository = remember {
        InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile()))
    }
    val bangumiProvider = remember(networkSettingsRepository) {
        BangumiProvider(networkSettingsRepository)
    }
    val builtInProvider = remember(bangumiProvider) { BuiltInProvider(bangumiProvider = bangumiProvider) }
    val probeClient = remember {
        HttpClient {
            followRedirects = false
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 5_000
                connectTimeoutMillis = 3_000
                socketTimeoutMillis = 4_000
            }
        }
    }
    val networkProbe = remember(probeClient) {
        ProviderNetworkProbe(probeClient) { Clock.System.now().toEpochMilliseconds() }
    }
    val networkController = remember(networkSettingsRepository, networkProbe) {
        NetworkToolboxController(scope, networkSettingsRepository, networkProbe)
    }
    val controller = remember(libraryRepository, progressRepository, browseHistoryRepository, downloadTaskRepositoryOverride) {
        // Home now loads manga, novels and anime through independent shelf requests.
        // The legacy mixed catalog is requested lazily for Rank and Library only.
        AppController(
            scope,
            listOf(builtInProvider, MockProvider(), bangumiProvider),
            autoLoadCatalog = false,
            libraryRepository = libraryRepository,
            progressRepository = progressRepository,
            browseHistoryRepository = browseHistoryRepository,
            downloadTaskRepository = downloadTaskRepositoryOverride,
        )
    }
    val homeController = remember(controller) { controller.newHomeController(scope) }
    val categoryController = remember(controller) { controller.newCategoryController(scope) }
    // Search state belongs to the app/navigation flow, not to the Search composable's temporary composition lifetime.
    val searchController = remember(controller, homeController) {
        controller.newSearchController(scope) {
            homeController.state.value.shelves[ContentType.ANIME]?.items.orEmpty()
        }
    }

    LaunchedEffect(searchController) {
        searchController.beginSession()
    }

    val state by controller.state.collectAsState()
    val homeState by homeController.state.collectAsState()
    val categoryState by categoryController.state.collectAsState()
    val networkState by networkController.state.collectAsState()
    val readerPreferences by readerPreferencesRepository.preferences.collectAsState()

    DisposableEffect(
        builtInProvider,
        bangumiProvider,
        probeClient,
        networkController,
        homeController,
        categoryController,
        searchController,
    ) {
        onDispose {
            builtInProvider.close()
            bangumiProvider.close()
            networkController.close()
            homeController.close()
            categoryController.close()
            searchController.close()
            probeClient.close()
        }
    }

    CopyAcgnTheme(darkThemeOverride = state.darkThemeOverride) {
        CompositionLocalProvider(LocalGlobalTraditionalToSimplified provides readerPreferences.convertTraditionalToSimplified) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(
                navController = navController,
                startDestination = HomeRoute,
            ) {
                composable<HomeRoute> {
                    MainTabDestination(
                        selectedTab = AppTab.HOME,
                        controller = controller,
                        state = state,
                        homeController = homeController,
                        homeState = homeState,
                        navController = navController,
                        categoryState = categoryState,
                        categoryController = categoryController,
                        searchController = searchController,
                        onOpenLocalVideos = onOpenLocalVideos,
                        onOpenDownloads = onOpenDownloads,
                    )
                }
                composable<CategoryRoute> {
                    MainTabDestination(
                        selectedTab = AppTab.CATEGORY,
                        controller = controller,
                        state = state,
                        homeController = homeController,
                        homeState = homeState,
                        navController = navController,
                        categoryState = categoryState,
                        categoryController = categoryController,
                        searchController = searchController,
                        onOpenLocalVideos = onOpenLocalVideos,
                        onOpenDownloads = onOpenDownloads,
                    )
                }
                composable<RankRoute> {
                    MainTabDestination(
                        selectedTab = AppTab.RANK,
                        controller = controller,
                        state = state,
                        homeController = homeController,
                        homeState = homeState,
                        navController = navController,
                        categoryState = categoryState,
                        categoryController = categoryController,
                        searchController = searchController,
                        onOpenLocalVideos = onOpenLocalVideos,
                        onOpenDownloads = onOpenDownloads,
                    )
                }
                composable<LibraryRoute> {
                    MainTabDestination(
                        selectedTab = AppTab.LIBRARY,
                        controller = controller,
                        state = state,
                        homeController = homeController,
                        homeState = homeState,
                        navController = navController,
                        categoryState = categoryState,
                        categoryController = categoryController,
                        searchController = searchController,
                        onOpenLocalVideos = onOpenLocalVideos,
                        onOpenDownloads = onOpenDownloads,
                    )
                }
                composable<ProfileRoute> {
                    MainTabDestination(
                        selectedTab = AppTab.PROFILE,
                        controller = controller,
                        state = state,
                        homeController = homeController,
                        homeState = homeState,
                        navController = navController,
                        categoryState = categoryState,
                        categoryController = categoryController,
                        searchController = searchController,
                        onOpenLocalVideos = onOpenLocalVideos,
                        onOpenDownloads = onOpenDownloads,
                    )
                }
                composable<SearchRoute> {
                    val searchState by searchController.state.collectAsState()
                    SearchScreen(
                        state = searchState,
                        onBack = { navController.popBackStack() },
                        onQueryChange = searchController::updateQuery,
                        onSearch = searchController::submitSearch,
                        onLoadMore = searchController::loadMore,
                        onSelectType = searchController::selectType,
                        onToggleFilter = searchController::toggleFilter,
                        onApplyFilters = searchController::applyFilters,
                        onOpenWork = { work ->
                            controller.openWork(work.id)
                            navController.navigate(DetailRoute(work.id.value))
                        },
                    )
                }
                composable<DetailRoute> { entry ->
                    val route = entry.toRoute<DetailRoute>()
                    val contentId = ContentId(route.contentId)
                    var isResolvingEpisode by remember(contentId) { mutableStateOf(false) }
                    var playbackResolutionJob by remember(contentId) { mutableStateOf<Job?>(null) }
                    var activePlaybackCoordinator by remember(contentId) { mutableStateOf<AnimePlaybackCoordinator?>(null) }
                    var playbackHandedOff by remember(contentId) { mutableStateOf(false) }
                    LaunchedEffect(contentId, state.detail?.summary?.id, state.isDetailLoading, state.errorMessage) {
                        val detailMatchesRoute = state.detail?.summary?.id == contentId
                        if (!detailMatchesRoute && !state.isDetailLoading && state.errorMessage == null) {
                            controller.openWork(contentId)
                        }
                    }
                    DisposableEffect(contentId) {
                        onDispose {
                            playbackResolutionJob?.cancel()
                            if (!playbackHandedOff) activePlaybackCoordinator?.close()
                            if (controller.state.value.destination == AppDestination.Detail(contentId)) {
                                controller.navigateBack()
                            }
                        }
                    }
                    DetailScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onToggleLibrary = controller::toggleCurrentLibraryEntry,
                        onRetry = { controller.openWork(contentId) },
                        onOpenDownloadedFile = { path -> onOpenDownloadedFile?.invoke(path) ?: false },
                        onRequestDownload = { selection ->
                            scope.launch {
                                try {
                                    val activeDetail = state.detail
                                    val plans = buildDownloadPlans(
                                        selection = selection,
                                        providerId = state.currentProviderId,
                                        readingRepository = controller.readingContentRepository,
                                        workCoverUrl = activeDetail?.summary?.coverUrl,
                                        animeStructure = activeDetail?.structure as? ContentStructure.Anime,
                                        resolvePlayback = builtInProvider::resolvePlayback,
                                    )
                                    if (plans.isEmpty()) {
                                        snackbarHostState.showSnackbar("没有可加入下载队列的内容。")
                                    } else if (onQueueDownloadPlans == null) {
                                        snackbarHostState.showSnackbar("当前平台暂不支持后台下载。")
                                    } else {
                                        onQueueDownloadPlans.invoke(plans)
                                        snackbarHostState.showSnackbar("已提交 ${plans.size} 个下载任务。")
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Throwable) {
                                    snackbarHostState.showSnackbar("创建下载任务失败：${failure.message?.takeIf(String::isNotBlank) ?: "未知错误"}")
                                }
                            }
                        },
                        onOpenEpisode = { selectedContentId, episode, line ->
                            when {
                                isResolvingEpisode -> Unit
                                state.currentProviderId != BuiltInProvider.PROVIDER_ID -> {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("当前数据源尚未接入原生番剧播放器。")
                                    }
                                }
                                onPlayOnlineVideo == null -> {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("当前平台暂不支持原生联网播放。")
                                    }
                                }
                                else -> {
                                    val work = state.detail?.summary
                                    val anime = state.detail?.structure as? ContentStructure.Anime
                                    if (work == null || anime == null) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("剧集信息已失效，请刷新作品详情后重试。")
                                        }
                                    } else {
                                        // Resolve from the still-active DetailRoute snapshot. The former
                                        // intermediate destination depended on state.detail after the
                                        // outgoing DetailRoute could clear it from its onDispose callback.
                                        val playbackCoordinator = createEpisodePlaybackCoordinator(
                                            structure = anime,
                                            contentId = selectedContentId,
                                            line = line,
                                            episode = episode,
                                            resolver = builtInProvider::resolvePlayback,
                                        )
                                        if (playbackCoordinator == null) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("当前分集未匹配到有效播放线路，请刷新作品详情后重试。")
                                            }
                                        } else {
                                            activePlaybackCoordinator = playbackCoordinator
                                            playbackHandedOff = false
                                            isResolvingEpisode = true
                                            scope.launch { snackbarHostState.showSnackbar("正在解析${episode.title}…") }
                                            playbackResolutionJob = scope.launch {
                                                try {
                                                    when (val result = playbackCoordinator.resolveNextPlayable()) {
                                                        is AnimePlaybackResolution.Ready -> {
                                                            playbackHandedOff = true
                                                            val activeLine = result.attempt.candidate.line
                                                            val seriesTargets = anime.episodes
                                                                .filter { it.lineId == activeLine.id }
                                                                .map { AnimePlaybackTarget(activeLine, it) }
                                                            onPlayOnlineVideo.invoke(
                                                                playbackCoordinator,
                                                                result.attempt,
                                                                "${work.title} - ${episode.title}",
                                                                anime,
                                                                seriesTargets,
                                                                builtInProvider::resolvePlayback,
                                                            )
                                                            // The Activity/session registry owns the coordinator from here.
                                                            activePlaybackCoordinator = null
                                                        }
                                                        is AnimePlaybackResolution.Exhausted -> {
                                                            val lastError = result.lastError?.takeIf(String::isNotBlank)
                                                            val suffix = lastError?.let { "最后错误：$it" }.orEmpty()
                                                            snackbarHostState.showSnackbar(
                                                                "已尝试 ${result.attemptedLines} 条线路，仍未找到可播放资源。$suffix",
                                                            )
                                                        }
                                                        AnimePlaybackResolution.Closed -> {
                                                            snackbarHostState.showSnackbar("播放解析已关闭，请重新选择剧集。")
                                                        }
                                                        AnimePlaybackResolution.AlreadyPlaying,
                                                        AnimePlaybackResolution.AlreadyResolving,
                                                        -> {
                                                            snackbarHostState.showSnackbar("当前剧集正在处理，请勿重复点击。")
                                                        }
                                                    }
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (failure: Throwable) {
                                                    playbackHandedOff = false
                                                    val detail = failure.message?.takeIf(String::isNotBlank) ?: "未知错误"
                                                    snackbarHostState.showSnackbar("启动播放失败：$detail")
                                                } finally {
                                                    if (!playbackHandedOff) {
                                                        playbackCoordinator.close()
                                                        if (activePlaybackCoordinator === playbackCoordinator) {
                                                            activePlaybackCoordinator = null
                                                        }
                                                    }
                                                    isResolvingEpisode = false
                                                    playbackResolutionJob = null
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        onOpenReading = { type, sectionId ->
                            val work = state.detail?.summary
                            if (work != null) {
                                navController.navigate(
                                    ReaderRoute(
                                        contentId = work.id.value,
                                        contentType = type.name,
                                        sectionId = sectionId,
                                        title = work.title,
                                    ),
                                )
                            }
                        },
                    )
                }
                composable<ReaderRoute> { entry ->
                    val route = entry.toRoute<ReaderRoute>()
                    val type = runCatching { ContentType.valueOf(route.contentType) }.getOrNull()
                    if (type == null || type == ContentType.ANIME) {
                        Text("当前阅读路由无效或内容类型暂不支持。")
                    } else {
                        val contentId = ContentId(route.contentId)
                        val readerController = remember(contentId, state.currentProviderId, readerPreferencesRepository) {
                            controller.newReaderController(scope, contentId, readerPreferencesRepository)
                        }
                        DisposableEffect(readerController) {
                            onDispose { readerController.close() }
                        }
                        ReaderScreen(
                            controller = readerController,
                            contentType = type,
                            sectionId = route.sectionId,
                            workTitle = route.title,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
                composable<NetworkToolboxRoute> {
                    NetworkToolboxScreen(
                        state = networkState,
                        controller = networkController,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<HomeMoreRoute> { entry ->
                    val route = entry.toRoute<HomeMoreRoute>()
                    val type = runCatching { ContentType.valueOf(route.contentType) }.getOrNull()
                    if (type == null) {
                        LoadingState()
                    } else {
                        HomeMoreScreen(
                            type = type,
                            state = homeState,
                            controller = homeController,
                            onBack = { navController.popBackStack() },
                            onOpenWork = { work ->
                                controller.openWork(work.id)
                                navController.navigate(DetailRoute(work.id.value))
                            },
                        )
                    }
                }
                composable<DataSourceManagementRoute> {
                    DataSourceManagementScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onSelectProvider = { providerId ->
                            if (providerId != state.currentProviderId) {
                                controller.selectProvider(providerId)
                                navController.navigate(HomeRoute) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                                    launchSingleTop = true
                                }
                            }
                        },
                        mirrorSettings = builtInProvider.mirrorSettings,
                        animeSourceSettings = builtInProvider.animeSourceSettings,
                        animeSourceOptions = builtInProvider.availableAnimeSources,
                        onRefreshContent = {
                            homeController.refresh()
                            categoryController.refresh()
                        },
                    )
                }
                composable<AppearanceSettingsRoute> {
                    AppearanceSettingsScreen(
                        state = state,
                        convertTraditionalToSimplified = readerPreferences.convertTraditionalToSimplified,
                        onBack = { navController.popBackStack() },
                        onSelectTheme = controller::setDarkThemeOverride,
                        onToggleTraditionalToSimplified = { enabled ->
                            scope.launch {
                                readerPreferencesRepository.update { it.copy(convertTraditionalToSimplified = enabled) }
                            }
                        },
                    )
                }
                composable<AboutRoute> {
                    AboutScreen(onBack = { navController.popBackStack() })
                }
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }
}

private suspend fun buildDownloadPlans(
    selection: DetailDownloadSelection,
    providerId: ProviderId,
    readingRepository: ReadingContentRepository,
    workCoverUrl: String?,
    animeStructure: ContentStructure.Anime?,
    resolvePlayback: suspend (com.copyacgn.domain.model.PlaybackRequest) -> com.copyacgn.domain.model.PlaybackSource,
): List<DownloadPlan> {
    val contentId = ContentId(selection.contentId)
    val sourceId = selection.contentId.substringBefore(':').takeIf(String::isNotBlank) ?: providerId.value
    return when (selection.contentType) {
        DownloadContentType.MANGA -> selection.items.map { item ->
            val chapter = readingRepository.mangaChapter(providerId, contentId, ChapterId(item.id))
            DownloadPlanFactory.mangaChapter(contentId, sourceId, selection.workTitle, chapter)
                .copy(itemId = item.id, groupId = item.groupId, itemTitle = item.title)
        }
        DownloadContentType.LIGHT_NOVEL -> selection.items.map { item ->
            val volume = readingRepository.novelVolume(providerId, contentId, VolumeId(item.id))
            DownloadPlanFactory.novelVolume(
                contentId = contentId,
                sourceId = sourceId,
                workTitle = selection.workTitle,
                author = selection.author,
                volume = volume,
                coverUrl = workCoverUrl,
            ).copy(itemId = item.id, groupId = item.groupId, itemTitle = item.title)
        }
        DownloadContentType.ANIME -> {
            val structure = animeStructure ?: error("动漫剧集目录已失效，请刷新详情后重试。")
            selection.items.map { item ->
                val lineId = item.groupId ?: error("剧集线路信息缺失。")
                val line = structure.lines.firstOrNull { it.id.value == lineId }
                    ?: error("所选剧集线路已不存在，请刷新详情后重试。")
                val episode = structure.episodes.firstOrNull { it.id.value == item.id && it.lineId.value == lineId }
                    ?: error("所选剧集已不存在，请刷新详情后重试。")
                val coordinator = createEpisodePlaybackCoordinator(
                    structure = structure,
                    contentId = contentId,
                    line = line,
                    episode = episode,
                    resolver = resolvePlayback,
                ) ?: error("当前剧集未匹配到有效播放线路。")
                try {
                    when (val resolution = coordinator.resolveNextPlayable()) {
                        is AnimePlaybackResolution.Ready -> {
                            val source = resolution.attempt.source
                            require(source.protocol == PlaybackProtocol.HLS) {
                                "该动漫线路没有返回 HLS 播放清单，不能按 HLS 导出。"
                            }
                            DownloadPlanFactory.animeHls(
                                contentId = contentId,
                                sourceId = sourceId,
                                workTitle = selection.workTitle,
                                episodeTitle = episode.title,
                                manifestUrl = source.uri,
                                requestHeaders = source.requestHeaders,
                                expiresAtEpochMs = source.expiresAtEpochMs,
                            ).copy(itemId = item.id, groupId = item.groupId, itemTitle = item.title)
                        }
                        is AnimePlaybackResolution.Exhausted -> error("剧集播放清单解析失败：${resolution.lastError ?: "没有可用线路"}")
                        AnimePlaybackResolution.Closed -> error("剧集解析已关闭。")
                        AnimePlaybackResolution.AlreadyPlaying, AnimePlaybackResolution.AlreadyResolving -> error("剧集正在处理中，请稍后重试。")
                    }
                } finally {
                    coordinator.close()
                }
            }
        }
    }
}

@Composable
private fun MainTabDestination(
    selectedTab: AppTab,
    controller: AppController,
    state: AppUiState,
    homeController: HomeController,
    homeState: HomeUiState,
    navController: NavHostController,
    categoryState: CategoryUiState,
    categoryController: CategoryController,
    searchController: SearchController,
    onOpenLocalVideos: (() -> Unit)?,
    onOpenDownloads: (() -> Unit)?,
) {
    LaunchedEffect(selectedTab) {
        controller.selectTab(selectedTab)
        if (selectedTab == AppTab.RANK || selectedTab == AppTab.LIBRARY) {
            controller.ensureCatalogLoaded()
        }
    }
    val tabState = if (
        state.selectedTab == selectedTab && state.destination == AppDestination.Main
    ) state else state.copy(
        destination = AppDestination.Main,
        selectedTab = selectedTab,
        errorMessage = null,
    )

    MainScaffold(
        selectedTab = selectedTab,
        controller = controller,
        state = tabState,
        homeController = homeController,
        homeState = homeState,
        onOpenSearch = {
            searchController.beginSession()
            navController.navigate(SearchRoute)
        },
        onNavigateTab = { navController.navigateToTab(it) },
        onOpenDetail = { workId ->
            controller.openWork(workId)
            navController.navigate(DetailRoute(workId.value))
        },
        onOpenHomeMore = { type -> navController.navigate(HomeMoreRoute(type.name)) },
        onOpenDataSources = { navController.navigate(DataSourceManagementRoute) },
        onOpenNetworkToolbox = { navController.navigate(NetworkToolboxRoute) },
        onOpenAppearance = { navController.navigate(AppearanceSettingsRoute) },
        onOpenAbout = { navController.navigate(AboutRoute) },
        onOpenLocalVideos = onOpenLocalVideos,
                        onOpenDownloads = onOpenDownloads,
        categoryState = categoryState,
        categoryController = categoryController,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
    selectedTab: AppTab,
    controller: AppController,
    state: AppUiState,
    homeController: HomeController,
    homeState: HomeUiState,
    onOpenSearch: () -> Unit,
    onNavigateTab: (AppTab) -> Unit,
    onOpenDetail: (ContentId) -> Unit,
    onOpenHomeMore: (ContentType) -> Unit,
    onOpenDataSources: () -> Unit,
    onOpenNetworkToolbox: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenLocalVideos: (() -> Unit)?,
    onOpenDownloads: (() -> Unit)?,
    categoryState: CategoryUiState,
    categoryController: CategoryController,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (selectedTab == AppTab.HOME) "CopyACGN" else selectedTab.label)
                        if (selectedTab == AppTab.HOME) {
                            Text(
                                displaySourceText(state.providerDisplayName),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                },
                actions = {
                    if (selectedTab in setOf(AppTab.HOME, AppTab.CATEGORY, AppTab.RANK)) {
                        IconButton(
                            onClick = {
                                when (selectedTab) {
                                    AppTab.HOME -> homeController.refresh()
                                    AppTab.CATEGORY -> categoryController.refresh()
                                    AppTab.RANK -> controller.refreshCatalog()
                                    else -> Unit
                                }
                            },
                            enabled = when (selectedTab) {
                                AppTab.HOME -> !homeState.isBusy
                                AppTab.CATEGORY -> !categoryState.isLoading && !categoryState.isLoadingMore
                                AppTab.RANK -> !state.isCatalogLoading
                                else -> true
                            },
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新目录")
                        }
                    }
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Rounded.Search, contentDescription = "搜索")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { onNavigateTab(tab) },
                        icon = { Icon(tab.icon(), tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            state.errorMessage?.let { ErrorBanner(it, controller::refreshCatalog) }
            when (selectedTab) {
                AppTab.HOME -> HomeScreen(
                    appState = state,
                    homeState = homeState,
                    controller = homeController,
                    onSelectType = controller::selectType,
                    onOpenWork = { onOpenDetail(it.id) },
                    onOpenMore = onOpenHomeMore,
                )
                AppTab.CATEGORY -> CategoryScreen(
                    state = categoryState,
                    providerId = state.currentProviderId,
                    controller = categoryController,
                    onOpenWork = { onOpenDetail(it.id) },
                )
                AppTab.RANK -> if (state.isCatalogLoading && state.catalog.isEmpty()) {
                    LoadingState()
                } else {
                    CollectionContent(
                        state = state,
                        onOpenWork = { onOpenDetail(it.id) },
                        onSelectType = controller::selectType,
                    )
                }
                AppTab.LIBRARY -> LibraryScreen(
                    state = state,
                    onOpenWork = { onOpenDetail(it.id) },
                    onSetPinned = controller::setPinned,
                    onSelectType = controller::selectType,
                )
                AppTab.PROFILE -> ProfileScreen(
                    state = state,
                    onOpenDataSources = onOpenDataSources,
                    onOpenNetworkToolbox = onOpenNetworkToolbox,
                    onOpenAppearance = onOpenAppearance,
                    onOpenAbout = onOpenAbout,
                    onOpenLocalVideos = onOpenLocalVideos,
                        onOpenDownloads = onOpenDownloads,
                    onOpenWork = { onOpenDetail(it.id) },
                )
            }
        }
    }
}

private fun NavHostController.navigateToTab(tab: AppTab) {
    when (tab) {
        AppTab.HOME -> navigateToMainTab(HomeRoute)
        AppTab.CATEGORY -> navigateToMainTab(CategoryRoute)
        AppTab.RANK -> navigateToMainTab(RankRoute)
        AppTab.LIBRARY -> navigateToMainTab(LibraryRoute)
        AppTab.PROFILE -> navigateToMainTab(ProfileRoute)
    }
}

private inline fun <reified T : Any> NavHostController.navigateToMainTab(route: T) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun AppTab.icon(): ImageVector = when (this) {
    AppTab.HOME -> Icons.Rounded.Home
    AppTab.CATEGORY -> Icons.AutoMirrored.Rounded.List
    AppTab.RANK -> Icons.Rounded.Star
    AppTab.LIBRARY -> Icons.Rounded.Favorite
    AppTab.PROFILE -> Icons.Rounded.Person
}
