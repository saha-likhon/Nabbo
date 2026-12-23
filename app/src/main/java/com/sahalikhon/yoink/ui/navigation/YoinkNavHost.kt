package com.sahalikhon.yoink.ui.navigation

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.feature.BrowserScreen
import com.sahalikhon.yoink.ui.history.HistoryScreen
import com.sahalikhon.yoink.ui.home.HomeScreen
import com.sahalikhon.yoink.ui.home.HomeViewModel
import com.sahalikhon.yoink.ui.queue.QueueScreen
import com.sahalikhon.yoink.ui.rememberYoinkViewModelFactory
import com.sahalikhon.yoink.ui.settings.SettingsScreen

/** A link received through ACTION_SEND. [nonce] makes sharing the same link twice a new event. */
data class SharedLink(val url: String, val nonce: Long)

private data class MainTab(val route: String, val labelRes: Int, val icon: ImageVector)

private val MAIN_TABS = listOf(
    MainTab(Routes.HOME, R.string.nav_home, Icons.Outlined.Home),
    MainTab(Routes.BROWSER, R.string.b11_browser_title, Icons.Outlined.Language),
    MainTab(Routes.QUEUE, R.string.nav_queue, Icons.Outlined.Download),
    MainTab(Routes.HISTORY, R.string.nav_history, Icons.Outlined.History),
    MainTab(Routes.SETTINGS, R.string.nav_settings, Icons.Outlined.Settings)
)

@Composable
fun YoinkNavHost(
    container: AppContainer,
    incomingLink: SharedLink?,
    onIncomingLinkConsumed: () -> Unit,
    openBrowser: Boolean = false,
    onBrowserOpened: () -> Unit = {}
) {
    val navController = rememberNavController()
    var openNetworkSettings by remember { mutableStateOf(false) }
    // Activity-scoped on purpose, so MainActivity's shared link can reach it from outside the Home destination.
    val homeViewModel: HomeViewModel = viewModel(factory = rememberYoinkViewModelFactory(container))
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    fun navigateMain(route: String) {
        if (destination?.route == route) return
        if (route == Routes.HOME) {
            // Home is the start destination and may already sit under a
            // pushed Queue entry (Home's download icon). navigate(HOME)
            // with launchSingleTop+restoreState no-ops in that state, so
            // the Downloads tab could not return Home (Likhon, 15 Dec).
            // Popping back to the existing Home entry always works.
            if (navController.popBackStack(Routes.HOME, inclusive = false)) return
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(openBrowser) {
        if (openBrowser) {
            navigateMain(Routes.BROWSER)
            onBrowserOpened()
        }
    }

    LaunchedEffect(incomingLink) {
        val link = incomingLink ?: return@LaunchedEffect
        if (destination?.route != Routes.HOME) navigateMain(Routes.HOME)
        homeViewModel.onSharedLink(link.url)
        onIncomingLinkConsumed()
    }

    Scaffold(
        bottomBar = {
            if (destination?.route in Routes.MAIN) {
                NavigationBar {
                    MAIN_TABS.forEach { tab ->
                        val label = stringResource(tab.labelRes)
                        NavigationBarItem(
                            selected = destination?.hierarchy?.any { it.route == tab.route } == true,
                            onClick = { navigateMain(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = label) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            // Inner screens bring their own Scaffold/top bar, so only the bottom bar's space is applied here.
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    container = container,
                    viewModel = homeViewModel,
                    onOpenQueue = { navigateMain(Routes.QUEUE) },
                    onOpenCookiesSettings = {
                        openNetworkSettings = true
                        navigateMain(Routes.SETTINGS)
                    }
                )
            }
            composable(Routes.HISTORY) {
                HistoryScreen(container = container, onBack = { navigateMain(Routes.HOME) })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    onBack = { navigateMain(Routes.HOME) },
                    openNetwork = openNetworkSettings,
                    onNetworkOpened = { openNetworkSettings = false }
                )
            }
            composable(Routes.BROWSER) {
                BrowserScreen(
                    onBack = { navigateMain(Routes.HOME) },
                    onDownloadUrl = { url ->
                        navigateMain(Routes.HOME)
                        homeViewModel.onSharedLink(url)
                    }
                )
            }
            composable(Routes.QUEUE) {
                QueueScreen(container = container, onBack = { navigateMain(Routes.HOME) })
            }
        }
    }
}
