// Modified by CopyACGN V1-A (2026-12-09): add the Android local-video host callback.
package com.copyacgn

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
import com.copyacgn.data.repository.SettingsProgressRepository
import com.copyacgn.data.repository.SettingsReaderPreferencesRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.playback.AnimePlaybackAttempt
import com.copyacgn.domain.playback.AnimePlaybackCoordinator
import com.copyacgn.domain.playback.AnimePlaybackPlanner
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
import com.copyacgn.ui.screens.AnimePlaybackScreen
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
@Serializable data class AnimePlaybackRoute(
    val contentId: String,
    val episodeId: String,
    val lineId: String,
    val workTitle: String,
    val episodeTitle: String,
    val lineTitle: String,
    val providerPath: String? = null,
)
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
    onPlayOnlineVideo: ((AnimePlaybackCoordinator, AnimePlaybackAttempt, String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()

    val localSettings = remember { Settings() }
    val libraryRepository = remember(localSettings) { SettingsLibraryRepository(localSettings) }
    val progressRepository = remember(localSettings) { SettingsProgressRepository(localSettings) }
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
    val controller = remember(libraryRepository, progressRepository) {
        // Home now loads manga, novels and anime through independent shelf requests.
        // The legacy mixed catalog is requested lazily for Rank and Library only.
        AppController(
            scope,
            listOf(builtInProvider, MockProvider(), bangumiProvider),
            autoLoadCatalog = false,
            libraryRepository = libraryRepository,
            progressRepository = progressRepository,
        )
    }
    val homeController = remember(controller) { controller.newHomeController(scope) }
    val categoryController = remember(controller) { controller.newCategoryController(scope) }
    // Search state belongs to the app/navigation flow, not to the Search composable's temporary composition lifetime.
    val searchController = remember(controller) { controller.newSearchController(scope) }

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
                    LaunchedEffect(contentId, state.detail?.summary?.id, state.isDetailLoading, state.errorMessage) {
                        val detailMatchesRoute = state.detail?.summary?.id == contentId
                        if (!detailMatchesRoute && !state.isDetailLoading && state.errorMessage == null) {
                            controller.openWork(contentId)
                        }
                    }
                    DisposableEffect(contentId) {
                        onDispose {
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
                        onOpenEpisode = { selectedContentId, episode, line ->
                            val work = state.detail?.summary
                            if (work != null) {
                                navController.navigate(
                                    AnimePlaybackRoute(
                                        contentId = selectedContentId.value,
                                        episodeId = episode.id.value,
                                        lineId = line.id.value,
                                        workTitle = work.title,
                                        episodeTitle = episode.title,
                                        lineTitle = line.title,
                                        providerPath = episode.providerPath,
                                    ),
                                )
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
                composable<AnimePlaybackRoute> { entry ->
                    val route = entry.toRoute<AnimePlaybackRoute>()
                    val animeStructure = state.detail?.structure as? ContentStructure.Anime
                    val playbackPlan = remember(animeStructure, route.contentId, route.episodeId, route.lineId) {
                        val structure = animeStructure ?: return@remember null
                        val line = structure.lines.firstOrNull { it.id.value == route.lineId }
                        val episode = structure.episodes.firstOrNull {
                            it.id.value == route.episodeId && it.lineId.value == route.lineId
                        }
                        if (line == null || episode == null) return@remember null
                        val target = AnimePlaybackTarget(line, episode)
                        target to AnimePlaybackPlanner.candidates(structure, ContentId(route.contentId), target)
                    }
                    var playbackRetry by remember(route.contentId, route.episodeId, route.lineId) { mutableStateOf(0) }
                    val coordinator = remember(playbackPlan, playbackRetry) {
                        playbackPlan?.let { (_, candidates) ->
                            AnimePlaybackCoordinator(candidates, builtInProvider::resolvePlayback)
                        }
                    }
                    var isResolvingPlayback by remember(coordinator) { mutableStateOf(true) }
                    var playbackError by remember(coordinator) { mutableStateOf<String?>(null) }
                    var handedOff by remember(coordinator) { mutableStateOf(false) }

                    DisposableEffect(coordinator) {
                        onDispose {
                            if (!handedOff) coordinator?.close()
                        }
                    }
                    LaunchedEffect(coordinator, playbackRetry) {
                        isResolvingPlayback = true
                        playbackError = null
                        when {
                            state.currentProviderId != BuiltInProvider.PROVIDER_ID -> {
                                isResolvingPlayback = false
                                playbackError = "当前选择的数据源没有接入 CopyACGN 的番剧播放解析器。"
                            }
                            onPlayOnlineVideo == null -> {
                                isResolvingPlayback = false
                                playbackError = "当前平台暂不支持原生联网播放。"
                            }
                            coordinator == null -> {
                                isResolvingPlayback = false
                                playbackError = "当前分集信息已失效，请返回作品详情刷新后重试。"
                            }
                            else -> when (val result = coordinator.resolveNextPlayable()) {
                                is AnimePlaybackResolution.Ready -> {
                                    isResolvingPlayback = false
                                    handedOff = true
                                    onPlayOnlineVideo.invoke(
                                        coordinator,
                                        result.attempt,
                                        "${route.workTitle} - ${route.episodeTitle}",
                                    )
                                    // The native Activity now owns the session. Back returns to Detail, not this route.
                                    navController.popBackStack()
                                }
                                is AnimePlaybackResolution.Exhausted -> {
                                    isResolvingPlayback = false
                                    playbackError = buildString {
                                        append("已按顺序尝试 ${result.attemptedLines} 条线路。")
                                        result.lastError?.takeIf(String::isNotBlank)?.let {
                                            append("最后错误：")
                                            append(it)
                                        }
                                    }
                                }
                                AnimePlaybackResolution.Closed -> Unit
                                AnimePlaybackResolution.AlreadyPlaying,
                                AnimePlaybackResolution.AlreadyResolving,
                                -> {
                                    isResolvingPlayback = false
                                    playbackError = "播放会话状态异常，请重试。"
                                }
                            }
                        }
                    }

                    AnimePlaybackScreen(
                        workTitle = route.workTitle,
                        episodeTitle = route.episodeTitle,
                        lineTitle = route.lineTitle,
                        isResolving = isResolvingPlayback,
                        resolutionError = playbackError,
                        onRetry = { playbackRetry++ },
                        onBack = { navController.popBackStack() },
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
