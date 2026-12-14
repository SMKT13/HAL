package `in`.smkt.vimana.ui

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

/** The primary destinations. Plan was added with the owner's approval (2026-12-12); do not add more without approval. */
enum class Tab(val route: String, val label: String, @DrawableRes val icon: Int) {
    ANALYSIS("analysis", "Analysis", R.drawable.ic_analysis),
    PORTFOLIO("portfolio", "Portfolio", R.drawable.ic_portfolio),
    PLAN("plan", "Plan", R.drawable.ic_plan),
    SIGNALS("signals", "Signals", R.drawable.ic_signals),
    ASK("ask", "Ask", R.drawable.ic_ask),
}

private const val SETTINGS = "settings"
private const val NOTIFICATIONS = "notifications"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VimanaUi(factory: ViewModelProvider.Factory) {
    val nav = rememberNavController()
    val notificationsVm: `in`.smkt.vimana.ui.notifications.NotificationsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = factory)
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val onTab = Tab.entries.any { it.route == route }
    // Tablets and landscape foldables (600dp and wider) get a side rail instead of the bottom bar.
    val windowWidth = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    val wide = with(androidx.compose.ui.platform.LocalDensity.current) { windowWidth.toDp() } >= RAIL_MIN_WIDTH
    val goTo: (Tab) -> Unit = { tab ->
        nav.navigate(tab.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val isSelected: (Tab) -> Boolean = { tab -> entry?.destination?.hierarchy?.any { it.route == tab.route } == true }

    // Aurora backdrop behind every screen; bars and cards are drawn over it.
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize().background(`in`.smkt.vimana.ui.theme.LocalVimanaColors.current.backdrop),
    ) {
    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = {
                    val spot by notificationsVm.spot.collectAsStateWithLifecycle()
                    TopTitle(route, spot)
                },
                navigationIcon = {
                    if (!onTab && route != null) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                    }
                },
                actions = {
                    if (onTab) {
                        val unread by notificationsVm.unread.collectAsStateWithLifecycle()
                        IconButton(onClick = { nav.navigate(NOTIFICATIONS) }) {
                            androidx.compose.material3.BadgedBox(badge = { if (unread > 0) androidx.compose.material3.Badge { Text(if (unread > 99) "99+" else "$unread") } }) {
                                Icon(painterResource(R.drawable.ic_notifications),
                                    contentDescription = if (unread > 0) "Notifications, $unread new" else "Notifications")
                            }
                        }
                        IconButton(onClick = { nav.navigate(SETTINGS) }) {
                            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            )
        },
        bottomBar = {
            if (onTab && !wide) Column {
                androidx.compose.material3.HorizontalDivider(color = `in`.smkt.vimana.ui.theme.LocalVimanaColors.current.cardBorder)
                NavigationBar(containerColor = `in`.smkt.vimana.ui.theme.LocalVimanaColors.current.barFill, tonalElevation = 0.dp) {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = isSelected(tab),
                        onClick = { goTo(tab) },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label) },
                    )
                }
            } }
        },
    ) { padding ->
        androidx.compose.foundation.layout.Row(Modifier.padding(padding)) {
        if (onTab && wide) TabRail(isSelected, goTo)
        NavHost(
            nav, startDestination = Tab.ANALYSIS.route, modifier = Modifier.weight(1f),
            enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)) },
            exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) },
        ) {
            composable(Tab.ANALYSIS.route) { AnalysisScreen(factory, onOpenSettings = { nav.navigate(SETTINGS) }) }
            composable(Tab.PORTFOLIO.route) { PortfolioScreen(factory) }
            composable(Tab.SIGNALS.route) { `in`.smkt.vimana.ui.signals.SignalsScreen(factory) }
            composable(Tab.PLAN.route) {
                `in`.smkt.vimana.ui.plan.PlanScreen(factory, onExplain = {
                    nav.navigate(Tab.ASK.route) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                })
            }
            composable(Tab.ASK.route) { AskScreen(factory, onOpenSettings = { nav.navigate(SETTINGS) }) }
            composable(SETTINGS) { SettingsScreen(factory) }
            composable(NOTIFICATIONS) { NotificationsScreen(factory) }
        }
        }
    }
    }
}

private val RAIL_MIN_WIDTH = 600.dp

@Composable
private fun TabRail(isSelected: (Tab) -> Boolean, goTo: (Tab) -> Unit) {
    androidx.compose.material3.NavigationRail(
        containerColor = `in`.smkt.vimana.ui.theme.LocalVimanaColors.current.barFill,
        modifier = Modifier.testTag("tab_rail"),
    ) {
        Tab.entries.forEach { tab ->
            androidx.compose.material3.NavigationRailItem(
                selected = isSelected(tab),
                onClick = { goTo(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(tab.label) },
            )
        }
    }
}

/** Tab name, with a small HAL price line on tabs other than Analysis (which shows the price itself). */
@Composable
private fun TopTitle(route: String?, spot: `in`.smkt.vimana.data.db.QuoteEntity?) {
    val tab = Tab.entries.firstOrNull { it.route == route }
    val title = when (route) { SETTINGS -> "Settings"; NOTIFICATIONS -> "Notifications"; else -> tab?.label ?: "Vimana" }
    Column {
        Text(title, fontWeight = FontWeight.SemiBold)
        if (tab != null && tab != Tab.ANALYSIS && spot != null) {
            val last = `in`.smkt.vimana.core.money.Paise(spot.lastPaise)
            val pct = spot.previousClosePaise?.takeIf { it != 0L }?.let { (spot.lastPaise - it) * 100.0 / it }
            Text(
                "HAL " + `in`.smkt.vimana.core.money.IndianFormat.price(last) +
                    (pct?.let { "  " + `in`.smkt.vimana.core.money.IndianFormat.percent(it) } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = `in`.smkt.vimana.ui.common.signColor(pct),
            )
        }
    }
}
