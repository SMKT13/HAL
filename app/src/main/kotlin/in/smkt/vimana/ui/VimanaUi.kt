package `in`.smkt.vimana.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import `in`.smkt.vimana.ui.common.Motion
import `in`.smkt.vimana.ui.common.reduceMotion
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
import androidx.compose.material3.NavigationBarItemDefaults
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
import `in`.smkt.vimana.ui.portfolio.PayoffScreen
import `in`.smkt.vimana.ui.portfolio.PortfolioScreen
import `in`.smkt.vimana.ui.settings.SettingsScreen
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.notifications.NotificationsViewModel
import `in`.smkt.vimana.ui.plan.PlanScreen
import `in`.smkt.vimana.ui.signals.SignalsScreen
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

/**
 * The primary destinations, in bar order. The owner approved the 2026-12-15 redesign: Plan became Today (the home
 * screen), Analysis became Market and Signals became Ideas. Routes are unchanged. Do not add more without approval.
 */
enum class Tab(val route: String, val label: String, @DrawableRes val icon: Int) {
    PLAN("plan", "Today", R.drawable.ic_today),
    PORTFOLIO("portfolio", "Portfolio", R.drawable.ic_portfolio),
    ANALYSIS("analysis", "Market", R.drawable.ic_analysis),
    SIGNALS("signals", "Ideas", R.drawable.ic_signals),
    ASK("ask", "Ask", R.drawable.ic_ask),
}

private const val SETTINGS = "settings"
private const val PAYOFF = "payoff"
private val DETAIL = setOf(SETTINGS, PAYOFF, NOTIFICATIONS)
private const val FADE_IN = 180
private const val FADE_OUT = 120
private const val SLIDE_PARTS = 3

/** A detail screen slides in from the side by a third of the width; anything else cross-fades. None when motion is off. */
private fun enterFor(route: String?, still: Boolean): EnterTransition = when {
    still -> EnterTransition.None
    route in DETAIL -> slideInHorizontally(tween(Motion.ROLL)) { it / SLIDE_PARTS } + fadeIn(tween(FADE_IN))
    else -> fadeIn(tween(FADE_IN))
}

private fun exitFor(route: String?, still: Boolean): ExitTransition = when {
    still -> ExitTransition.None
    route in DETAIL -> slideOutHorizontally(tween(Motion.ROLL)) { it / SLIDE_PARTS } + fadeOut(tween(FADE_OUT))
    else -> fadeOut(tween(FADE_OUT))
}
private const val NOTIFICATIONS = "notifications"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VimanaUi(factory: ViewModelProvider.Factory) {
    val nav = rememberNavController()
    val notificationsVm: NotificationsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = factory)
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val onTab = Tab.entries.any { it.route == route }
    // Tablets and landscape foldables (600dp and wider) get a side rail instead of the bottom bar.
    val windowWidth = LocalWindowInfo.current.containerSize.width
    val wide = with(LocalDensity.current) { windowWidth.toDp() } >= RAIL_MIN_WIDTH
    val goTo: (Tab) -> Unit = { tab ->
        nav.navigate(tab.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val isSelected: (Tab) -> Boolean = { tab -> entry?.destination?.hierarchy?.any { it.route == tab.route } == true }

    // Solid ground behind every screen; bars and cards are drawn over it.
    Box(
        Modifier.fillMaxSize().background(LocalVimanaColors.current.backdrop),
    ) {
    Scaffold(
        containerColor = Color.Transparent,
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
                            BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else "$unread") } }) {
                                Icon(painterResource(R.drawable.ic_notifications),
                                    contentDescription = if (unread > 0) "Notifications, $unread new" else "Notifications")
                            }
                        }
                        IconButton(onClick = { nav.navigate(SETTINGS) }) {
                            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        bottomBar = {
            if (onTab && !wide) Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = LocalVimanaColors.current.barFill, tonalElevation = 0.dp) {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = isSelected(tab),
                        onClick = { goTo(tab) },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        ),
                    )
                }
            } }
        },
    ) { padding ->
        Row(Modifier.padding(padding)) {
        if (onTab && wide) TabRail(isSelected, goTo)
        val still = reduceMotion()
        NavHost(
            nav, startDestination = Tab.PLAN.route, modifier = Modifier.weight(1f),
            // Tabs cross-fade; detail screens (Settings, Payoff, Notifications) slide in from the side and back out.
            enterTransition = { enterFor(targetState.destination.route, still) },
            exitTransition = { exitFor(null, still) },
            popEnterTransition = { enterFor(null, still) },
            popExitTransition = { exitFor(initialState.destination.route, still) },
        ) {
            composable(Tab.ANALYSIS.route) { AnalysisScreen(factory, onOpenSettings = { nav.navigate(SETTINGS) }) }
            composable(Tab.PORTFOLIO.route) { PortfolioScreen(factory, onOpenPayoff = { nav.navigate(PAYOFF) }) }
            composable(PAYOFF) { PayoffScreen(factory) }
            composable(Tab.SIGNALS.route) { SignalsScreen(factory) }
            composable(Tab.PLAN.route) {
                PlanScreen(factory, onExplain = { goTo(Tab.ASK) }, onOpen = { goTo(it) })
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

/** Tabs whose title carries the small HAL price; Today and Market show the price themselves. */
private val TICKER_TABS = setOf<Tab?>(Tab.PORTFOLIO, Tab.SIGNALS, Tab.ASK)

@Composable
private fun TabRail(isSelected: (Tab) -> Boolean, goTo: (Tab) -> Unit) {
    NavigationRail(
        containerColor = LocalVimanaColors.current.barFill,
        modifier = Modifier.testTag("tab_rail"),
    ) {
        Tab.entries.forEach { tab ->
            NavigationRailItem(
                selected = isSelected(tab),
                onClick = { goTo(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(tab.label) },
            )
        }
    }
}

/** Tab name, with a small HAL price line on tabs other than Today and Market (which show the price themselves). */
@Composable
private fun TopTitle(route: String?, spot: QuoteEntity?) {
    val tab = Tab.entries.firstOrNull { it.route == route }
    val title = when (route) { SETTINGS -> "Settings"; PAYOFF -> "Payoff"; NOTIFICATIONS -> "Notifications"; else -> tab?.label ?: "Vimana" }
    Column {
        Text(title, fontWeight = FontWeight.SemiBold)
        if (tab in TICKER_TABS && spot != null) {
            val last = Paise(spot.lastPaise)
            val pct = spot.previousClosePaise?.takeIf { it != 0L }?.let { (spot.lastPaise - it) * 100.0 / it }
            Text(
                "HAL " + IndianFormat.price(last) +
                    (pct?.let { "  " + IndianFormat.percent(it) } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = signColor(pct),
            )
        }
    }
}
