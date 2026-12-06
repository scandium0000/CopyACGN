package com.copyacgn

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.copyacgn.ui.components.ErrorBanner
import com.copyacgn.ui.components.LoadingState
import com.copyacgn.ui.screens.CollectionContent
import com.copyacgn.ui.screens.DetailScreen
import com.copyacgn.ui.screens.LibraryScreen
import com.copyacgn.ui.screens.ProfileScreen
import com.copyacgn.ui.screens.SearchScreen
import com.copyacgn.ui.state.AppController
import com.copyacgn.ui.state.AppDestination
import com.copyacgn.ui.state.AppTab
import com.copyacgn.ui.theme.CopyAcgnTheme

@Composable
fun App() {
    val scope = rememberCoroutineScope()
    val controller = remember { AppController(scope) }
    val state by controller.state.collectAsState()

    CopyAcgnTheme(darkThemeOverride = state.darkThemeOverride) {
        Surface(modifier = Modifier.fillMaxSize()) {
            when (val destination = state.destination) {
                AppDestination.Main -> MainScaffold(controller = controller, state = state)
                AppDestination.Search -> SearchScreen(
                    state = state,
                    onBack = controller::navigateBack,
                    onQueryChange = controller::updateQuery,
                    onSearch = controller::submitSearch,
                    onSelectType = controller::selectType,
                    onOpenWork = { controller.openWork(it.id) },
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
    state: com.copyacgn.ui.state.AppUiState,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.selectedTab == AppTab.HOME) "CopyACGN" else state.selectedTab.label) },
                actions = {
                    IconButton(onClick = controller::openSearch) {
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
                        icon = { Icon(tab.icon(), contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            state.errorMessage?.let {
                ErrorBanner(message = it, onRetry = controller::refreshCatalog)
            }
            when {
                state.isCatalogLoading && state.catalog.isEmpty() -> LoadingState()
                state.selectedTab == AppTab.LIBRARY -> LibraryScreen(
                    state = state,
                    onOpenWork = { controller.openWork(it.id) },
                    onSetPinned = controller::setPinned,
                )
                state.selectedTab == AppTab.PROFILE -> ProfileScreen(
                    state = state,
                    onSelectTheme = controller::setDarkThemeOverride,
                )
                else -> CollectionContent(
                    state = state,
                    onOpenWork = { controller.openWork(it.id) },
                    onSelectType = controller::selectType,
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

private fun isPinned(
    state: com.copyacgn.ui.state.AppUiState,
    destination: AppDestination.Detail,
): Boolean = state.library.firstOrNull { it.contentId == destination.contentId }?.pinned == true
