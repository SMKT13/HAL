package `in`.smkt.vimana.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import `in`.smkt.vimana.R
import `in`.smkt.vimana.ui.analysis.AnalysisScreen
import `in`.smkt.vimana.ui.ask.AskScreen
import `in`.smkt.vimana.ui.notifications.NotificationsScreen
import `in`.smkt.vimana.ui.portfolio.PortfolioScreen
import `in`.smkt.vimana.ui.settings.SettingsScreen

/** The three primary destinations. Do not add more without approval. */
enum class Tab(val route: String, val label: String, @DrawableRes val icon: Int) {
    ANALYSIS("analysis", "Analysis", R.drawable.ic_analysis),
    PORTFOLIO("portfolio", "Portfolio", R.drawable.ic_portfolio),
    ASK("ask", "Ask Vimana", R.drawable.ic_ask),
}

private const val SETTINGS = "settings"
private const val NOTIFICATIONS = "notifications"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VimanaUi(factory: ViewModelProvider.Factory) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val onTab = Tab.entries.any { it.route == route }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (route) { SETTINGS -> "Settings"; NOTIFICATIONS -> "Notifications"; else -> "Vimana" },
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    if (!onTab && route != null) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                    }
                },
                actions = {
                    if (onTab) {
                        IconButton(onClick = { nav.navigate(NOTIFICATIONS) }) {
                            Icon(painterResource(R.drawable.ic_notifications), contentDescription = "Notifications")
                        }
                        IconButton(onClick = { nav.navigate(SETTINGS) }) {
                            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (onTab) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = entry?.destination?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Tab.ANALYSIS.route, modifier = Modifier.padding(padding)) {
            composable(Tab.ANALYSIS.route) { AnalysisScreen(factory, onOpenSettings = { nav.navigate(SETTINGS) }) }
            composable(Tab.PORTFOLIO.route) { PortfolioScreen(factory) }
            composable(Tab.ASK.route) { AskScreen(factory, onOpenSettings = { nav.navigate(SETTINGS) }) }
            composable(SETTINGS) { SettingsScreen(factory) }
            composable(NOTIFICATIONS) { NotificationsScreen() }
        }
    }
}
