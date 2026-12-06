package app.wary.ui.nav

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.wary.DeepLink
import app.wary.ui.home.HomeScreen
import app.wary.ui.report.ReportScreen
import app.wary.ui.scan.ScanScreen
import app.wary.ui.settings.SettingsScreen
import app.wary.ui.wallet.WalletScreen
import app.wary.ui.wallet.WalletViewScreen
import app.wary.ui.watch.WatchlistScreen
import kotlin.reflect.KClass

private data class Tab(val route: Any, val routeClass: KClass<*>, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(HomeRoute, HomeRoute::class, "Check", Icons.Rounded.Shield),
    Tab(WalletRoute, WalletRoute::class, "Wallet", Icons.Rounded.AccountBalanceWallet),
    Tab(WatchlistRoute, WatchlistRoute::class, "Alerts", Icons.Rounded.NotificationsActive),
)

class Navigator(private val nav: NavHostController) {
    fun report(mint: String, swap: String? = null) {
        val top = nav.currentBackStackEntry?.takeIf { it.destination.hasRoute(ReportRoute::class) }
        nav.navigate(ReportRoute(mint, swap)) { launchSingleTop = reusesTopReport(top?.toRoute<ReportRoute>()?.mint, mint, swap) }
    }
    fun wallet(address: String) = nav.navigate(WalletViewRoute(address)) { launchSingleTop = true }
    fun scan() = nav.navigate(ScanRoute) { launchSingleTop = true }
    fun settings() = nav.navigate(SettingsRoute) { launchSingleTop = true }
    fun tab(route: Any) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    fun back() = nav.popBackStack()
    fun home(query: String? = null) {
        pendingQuery = query
        tab(HomeRoute)
    }

    var pendingQuery: String? = null
}

// Single-top matches any report entry on top, together with the view models it already holds, so reusing one for
// another token showed an old report. A swap link needs its own entry for the sheet.
internal fun reusesTopReport(topMint: String?, mint: String, swap: String?): Boolean = swap == null && topMint == mint

@Composable
fun WaryNavHost(pendingLink: DeepLink?, onLinkConsumed: () -> Unit) {
    val nav = rememberNavController()
    val navigator = remember(nav) { Navigator(nav) }
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val showBar = tabs.any { tab -> destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true }

    LaunchedEffect(pendingLink) {
        when (val link = pendingLink) {
            is DeepLink.Token -> navigator.report(link.mint, link.swap)
            is DeepLink.Text -> navigator.home(link.text)
            DeepLink.Scan -> navigator.scan()
            DeepLink.Watchlist -> navigator.tab(WatchlistRoute)
            null -> return@LaunchedEffect
        }
        onLinkConsumed()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (showBar) {
                NavigationBar {
                    tabs.forEach { tab ->
                        val selected = destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigator.tab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = HomeRoute,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
        ) {
            composable<HomeRoute> { HomeScreen(navigator) }
            composable<WalletRoute> { WalletScreen(navigator) }
            composable<WatchlistRoute> { WatchlistScreen(navigator) }
            composable<ReportRoute> { entry ->
                val route = entry.toRoute<ReportRoute>()
                ReportScreen(mint = route.mint, swapSide = route.swap, navigator = navigator)
            }
            composable<WalletViewRoute> { entry -> WalletViewScreen(entry.toRoute<WalletViewRoute>().address, navigator) }
            composable<ScanRoute> { ScanScreen(navigator) }
            composable<SettingsRoute> { SettingsScreen(navigator) }
        }
    }
}
