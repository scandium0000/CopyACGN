package com.copyacgn

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.copyacgn.data.provider.BuiltInProvider
import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.provider.bangumi.BangumiProvider
import com.copyacgn.data.network.ProviderNetworkProbe
import com.copyacgn.data.repository.InMemoryProviderNetworkSettingsRepository
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.screens.*
import com.copyacgn.ui.state.*
import com.copyacgn.ui.theme.CopyAcgnTheme
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
@Composable
fun App() {
    val scope = rememberCoroutineScope()
    val builtInProvider = remember { BuiltInProvider() }
    val networkSettingsRepository = remember {
        InMemoryProviderNetworkSettingsRepository(listOf(BangumiProvider.defaultProfile()))
    }
    val bangumiProvider = remember(networkSettingsRepository) { BangumiProvider(networkSettingsRepository) }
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
    val controller = remember { AppController(scope, listOf(builtInProvider, MockProvider(), bangumiProvider)) }
    val searchController = remember(controller) { controller.newSearchController(scope) }
    val categoryController = remember(controller) { controller.newCategoryController(scope) }
    val categoryState by categoryController.state.collectAsState()
    val state by controller.state.collectAsState()
    val searchState by searchController.state.collectAsState()
    val networkState by networkController.state.collectAsState()

    DisposableEffect(builtInProvider, bangumiProvider, probeClient, networkController, categoryController) {
        onDispose {
            builtInProvider.close()
            bangumiProvider.close()
            networkController.close()
            categoryController.close()
            probeClient.close()
        }
    }

    CopyAcgnTheme(darkThemeOverride = state.darkThemeOverride) {
        Surface(modifier = Modifier.fillMaxSize()) {
            when (val destination = state.destination) {
                AppDestination.Main -> MainScaffold(
                    controller = controller,
                    state = state,
                    onOpenSearch = {
                        searchController.beginSession()
                        controller.openSearch()
                    },
                    networkState = networkState,
                    networkController = networkController,
                    categoryState = categoryState,
                    categoryController = categoryController,
                )
                AppDestination.Search -> SearchScreen(
                    state = searchState,
                    onBack = {
                        searchController.endSession()
                        controller.navigateBack()
                    },
                    onQueryChange = searchController::updateQuery,
                    onSearch = searchController::submitSearch,
                    onLoadMore = searchController::loadMore,
                    onSelectType = searchController::selectType,
                    onToggleFilter = searchController::toggleFilter,
                    onApplyFilters = searchController::applyFilters,
                    onOpenWork = {
                        searchController.endSession()
                        controller.openWork(it.id)
                    },
                )
                is AppDestination.Detail -> DetailScreen(
                    state = state,
                    onBack = controller::navigateBack,
                    onToggleLibrary = controller::toggleCurrentLibraryEntry,
                    onTogglePinned = {
                        controller.setPinned(destination.contentId, !isPinned(state, destination))
                    },
                    onRetry = { controller.openWork(destination.contentId) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
    controller: AppController,
    state: AppUiState,
    onOpenSearch: () -> Unit,
    networkState: NetworkToolboxUiState,
    networkController: NetworkToolboxController,
    categoryState: CategoryUiState,
    categoryController: CategoryController,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (state.selectedTab == AppTab.HOME) "CopyACGN" else state.selectedTab.label)
                        if (state.selectedTab == AppTab.HOME) {
                            Text(
                                state.providerDisplayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                },
                actions = {
                    if (state.selectedTab in setOf(AppTab.HOME, AppTab.CATEGORY, AppTab.RANK)) {
                        IconButton(
                            onClick = controller::refreshCatalog,
                            enabled = !state.isCatalogLoading,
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
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = state.selectedTab == tab,
                        onClick = { controller.selectTab(tab) },
                        icon = { Icon(tab.icon(), tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            state.errorMessage?.let { ErrorBanner(it, controller::refreshCatalog) }
            when {
                state.selectedTab == AppTab.CATEGORY -> CategoryScreen(
                    state = categoryState,
                    providerId = state.currentProviderId,
                    controller = categoryController,
                    onOpenWork = {
                        categoryController.close()
                        controller.openWork(it.id)
                    },
                )
                state.isCatalogLoading && state.catalog.isEmpty() -> LoadingState()
                state.selectedTab == AppTab.LIBRARY -> LibraryScreen(
                    state,
                    { controller.openWork(it.id) },
                    controller::setPinned,
                    controller::selectType,
                )
                state.selectedTab == AppTab.PROFILE -> ProfileScreen(
                    state,
                    controller::setDarkThemeOverride,
                    controller::selectProvider,
                    networkState,
                    networkController,
                )
                else -> CollectionContent(
                    state,
                    { controller.openWork(it.id) },
                    controller::selectType,
                )
            }
        }
    }
}

private fun AppTab.icon(): ImageVector = when (this) {
    AppTab.HOME -> Icons.Rounded.Home
    AppTab.CATEGORY -> Icons.AutoMirrored.Rounded.List
    AppTab.RANK -> Icons.Rounded.Star
    AppTab.LIBRARY -> Icons.Rounded.Favorite
    AppTab.PROFILE -> Icons.Rounded.Person
}

private fun isPinned(state: AppUiState, destination: AppDestination.Detail): Boolean =
    state.library.firstOrNull { it.contentId == destination.contentId }?.pinned == true
