package com.copyacgn

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.provider.copymanga.CopyMangaProvider
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.screens.*
import com.copyacgn.ui.state.*
import com.copyacgn.ui.theme.CopyAcgnTheme

@Composable
fun App() {
    val scope = rememberCoroutineScope()
    val cloudProvider = remember { CopyMangaProvider() }
    val controller = remember { AppController(scope, listOf(MockProvider(), cloudProvider)) }
    DisposableEffect(cloudProvider) { onDispose { cloudProvider.close() } }
    val state by controller.state.collectAsState()
    CopyAcgnTheme(darkThemeOverride = state.darkThemeOverride) {
        Surface(modifier = Modifier.fillMaxSize()) {
            when (val destination = state.destination) {
                AppDestination.Main -> MainScaffold(controller, state)
                AppDestination.Search -> SearchScreen(state, controller::navigateBack, controller::updateQuery, controller::submitSearch, controller::selectType, { controller.openWork(it.id) })
                is AppDestination.Detail -> DetailScreen(state, controller::navigateBack, controller::toggleCurrentLibraryEntry, {
                    controller.setPinned(destination.contentId, !isPinned(state, destination))
                }, { controller.openWork(destination.contentId) })
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(controller: AppController, state: AppUiState) {
    Scaffold(topBar = {
        TopAppBar(title = {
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
        }, actions = {
            if (state.selectedTab in setOf(AppTab.HOME, AppTab.CATEGORY, AppTab.RANK)) {
                IconButton(onClick = controller::refreshCatalog, enabled = !state.isCatalogLoading) {
                    Icon(Icons.Rounded.Refresh, "刷新目录")
                }
            }
            IconButton(onClick = controller::openSearch) { Icon(Icons.Rounded.Search, "搜索") }
        })
    }, bottomBar = {
        NavigationBar { AppTab.entries.forEach { tab ->
            NavigationBarItem(state.selectedTab == tab, { controller.selectTab(tab) }, icon = { Icon(tab.icon(), tab.label) }, label = { Text(tab.label) })
        } }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            state.errorMessage?.let { ErrorBanner(it, controller::refreshCatalog) }
            when {
                state.isCatalogLoading && state.catalog.isEmpty() -> LoadingState()
                state.selectedTab == AppTab.LIBRARY -> LibraryScreen(
                    state,
                    { controller.openWork(it.id) },
                    controller::setPinned,
                    controller::selectType,
                )
                state.selectedTab == AppTab.PROFILE -> ProfileScreen(state, controller::setDarkThemeOverride, controller::selectProvider)
                else -> CollectionContent(state, { controller.openWork(it.id) }, controller::selectType)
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
private fun isPinned(state: AppUiState, destination: AppDestination.Detail) = state.library.firstOrNull { it.contentId == destination.contentId }?.pinned == true
