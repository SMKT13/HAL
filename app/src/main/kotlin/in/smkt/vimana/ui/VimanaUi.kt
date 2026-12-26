package `in`.smkt.vimana.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import `in`.smkt.vimana.ui.common.LocalShowExtras
import `in`.smkt.vimana.ui.settings.SettingsViewModel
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
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.ui.portfolio.PositionToolScreen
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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import `in`.smkt.vimana.ui.theme.NumberStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

/**
 * The primary destinations, in bar order. The owner approved the 2026-12-15 redesign: Plan became Today (the home
 * screen), Analysis became Market and Signals became Ideas. On 2026-12-26 the owner approved Portfolio becoming Position. Routes are
 * unchanged. Do not add more without approval.
 */
enum class Tab(val route: String, val label: String, @DrawableRes val icon: Int) {
    PLAN("plan", "Today", R.drawable.ic_today),
    PORTFOLIO("portfolio", "Position", R.drawable.ic_portfolio),
    ANALYSIS("analysis", "Market", R.drawable.ic_analysis),
    SIGNALS("signals", "Ideas", R.drawable.ic_signals),
    ASK("ask", "Ask", R.drawable.ic_ask),
}

private const val SETTINGS = "settings"
private val DETAIL = setOf(SETTINGS, NOTIFICATIONS) + PositionTool.entries.map { it.route }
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
    val extras = showExtras(factory, route, goTo)
    val tabs = visibleTabs(extras)
    val isSelected: (Tab) -> Boolean = { tab -> entry?.destination?.hierarchy?.any { it.route == tab.route } == true }

    // Solid ground behind every screen; bars and cards are drawn over it.
    Box(
        Modifier.fillMaxSize().background(LocalVimanaColors.current.backdrop),
    ) {
    CompositionLocalProvider(LocalShowExtras provides extras) {
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            Column {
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
                        BarAction(onClick = { nav.navigate(NOTIFICATIONS) }) {
                            BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else "$unread") } }) {
                                Icon(painterResource(R.drawable.ic_notifications),
                                    contentDescription = if (unread > 0) "Notifications, $unread new" else "Notifications")
                            }
                        }
                        BarAction(onClick = { nav.navigate(SETTINGS) }) {
                            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = LocalVimanaColors.current.barFill),
            )
            HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
            }
        },
        bottomBar = {
            if (onTab && !wide) Column {
                HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
                NavigationBar(containerColor = LocalVimanaColors.current.barFill, tonalElevation = 0.dp) {
                val scheme = MaterialTheme.colorScheme
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = isSelected(tab),
                        onClick = { goTo(tab) },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                        // Desk look: the chosen tab is white (slate-900 on light) on a slate pill; the rest are muted.
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = scheme.onSurface,
                            selectedTextColor = scheme.onSurface,
                            indicatorColor = scheme.surfaceVariant,
                            unselectedIconColor = scheme.onSurfaceVariant,
                            unselectedTextColor = scheme.onSurfaceVariant,
                        ),
                    )
                }
            } }
        },
    ) { padding ->
        // Consuming the bars' space first lets imePadding add only what the keyboard still covers, for every screen.
        Row(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
        if (onTab && wide) {
            val spot by notificationsVm.spot.collectAsStateWithLifecycle()
            val nifty by notificationsVm.nifty.collectAsStateWithLifecycle()
            TabRail(tabs, isSelected, goTo, spot, nifty)
        }
        val still = reduceMotion()
        NavHost(
            nav, startDestination = Tab.PLAN.route, modifier = Modifier.weight(1f),
            // Tabs cross-fade; detail screens (Settings, Notifications, the pages under Position) slide in from the side and back out.
            enterTransition = { enterFor(targetState.destination.route, still) },
            exitTransition = { exitFor(null, still) },
            popEnterTransition = { enterFor(null, still) },
            popExitTransition = { exitFor(initialState.destination.route, still) },
        ) {
            composable(Tab.ANALYSIS.route) { AnalysisScreen(factory, onOpenSettings = { nav.navigate(SETTINGS) }) }
            composable(Tab.PORTFOLIO.route) { PortfolioScreen(factory, onOpenTool = { nav.navigate(it.route) }) }
            PositionTool.entries.forEach { tool -> composable(tool.route) { PositionToolScreen(factory, tool) } }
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
}

private val RAIL_MIN_WIDTH = 600.dp

/** The tabs in the bar: all five, or without Ideas when the extra tools are off. */
internal fun visibleTabs(extras: Boolean): List<Tab> = Tab.entries.filter { extras || it != Tab.SIGNALS }

/** Settings' "Show extra tools" (1.13.0). Turning it off while on Ideas goes back to Today. */
@Composable
private fun showExtras(factory: ViewModelProvider.Factory, route: String?, goTo: (Tab) -> Unit): Boolean {
    val settingsVm: SettingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = factory)
    val extras = settingsVm.showExtras.collectAsStateWithLifecycle().value
    LaunchedEffect(extras, route) { if (leaveIdeas(extras, route)) goTo(Tab.PLAN) }
    // Not read yet: keep Ideas only if the app is reopening on it.
    return extras ?: (route == Tab.SIGNALS.route)
}

/** Leaves Ideas only once the switch is known to be off; while it is still loading (null) the app stays where it was. */
internal fun leaveIdeas(extras: Boolean?, route: String?) = extras == false && route == Tab.SIGNALS.route

/** Tabs whose title carries the small HAL price; Today and Market show the price themselves. */
private val TICKER_TABS = setOf<Tab?>(Tab.PORTFOLIO, Tab.SIGNALS, Tab.ASK)

/** The desk's sidebar on tablets and wide foldables: brand at the top, then one row per tab. */
@Composable
private fun TabRail(tabs: List<Tab>, isSelected: (Tab) -> Boolean, goTo: (Tab) -> Unit, spot: QuoteEntity? = null, nifty: QuoteEntity? = null) {
    val v = LocalVimanaColors.current
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxHeight().testTag("tab_rail")) {
        Column(
            Modifier.width(SIDEBAR_WIDTH).fillMaxHeight().background(v.barFill).padding(12.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Vimana", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
            Text("HAL analysis", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
            // As on the desk: the HAL price under the name, NIFTY 50 at the foot.
            SidebarQuote("NSE · HAL", spot, rupees = true)
            Spacer(Modifier.height(8.dp))
            tabs.forEach { tab ->
                val on = isSelected(tab)
                val shape = MaterialTheme.shapes.small
                Row(
                    Modifier.fillMaxWidth()
                        .clip(shape)
                        .then(if (on) Modifier.background(scheme.surfaceVariant) else Modifier)
                        .selectable(selected = on, role = Role.Tab, onClick = { goTo(tab) })
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val tint = if (on) scheme.onSurface else scheme.onSurfaceVariant
                    Icon(painterResource(tab.icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                    Text(tab.label, style = MaterialTheme.typography.labelLarge, color = tint,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
            Spacer(Modifier.weight(1f))
            SidebarQuote("NIFTY 50", nifty, rupees = false)
        }
        VerticalDivider(color = v.cardBorder)
    }
}

/** One price block in the sidebar: label, price in mono, today's change in colour; "No price yet" before a refresh. */
@Composable
private fun SidebarQuote(label: String, q: QuoteEntity?, rupees: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().border(1.dp, LocalVimanaColors.current.cardBorder, MaterialTheme.shapes.medium)
            .padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        if (q == null) {
            Text("No price yet", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            return@Column
        }
        Text((if (rupees) "₹" else "") + IndianFormat.price(Paise(q.lastPaise)), style = MaterialTheme.typography.titleMedium.merge(NumberStyle))
        q.previousClosePaise?.takeIf { it != 0L }?.let { prev ->
            val pct = (q.lastPaise - prev) * 100.0 / prev
            Text(IndianFormat.percent(pct), style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = signColor(pct))
        }
    }
}

private val SIDEBAR_WIDTH = 220.dp

/** A square, hairline-bordered top bar button, as on the desk; the touch target stays 48dp. */
@Composable
private fun BarAction(onClick: () -> Unit, content: @Composable () -> Unit) {
    // The default round shape cut the corners off the square border.
    IconButton(onClick = onClick, shape = MaterialTheme.shapes.small) {
        Box(
            Modifier.size(36.dp).border(1.dp, LocalVimanaColors.current.cardBorder, MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/**
 * Breadcrumb title ("Vimana / Position") as one text, so the tab name is not a second exact match for the tab label.
 * Tabs other than Today and Market add a small HAL price line (those two show the price themselves).
 */
@Composable
private fun TopTitle(route: String?, spot: QuoteEntity?) {
    val tab = Tab.entries.firstOrNull { it.route == route }
    val title = when (route) {
        SETTINGS -> "Settings"
        NOTIFICATIONS -> "Alerts"
        else -> tab?.label ?: PositionTool.entries.firstOrNull { it.route == route }?.title
    }
    val scheme = MaterialTheme.colorScheme
    Column {
        Text(
            buildAnnotatedString {
                if (title == null) {
                    append("Vimana")
                } else {
                    withStyle(SpanStyle(color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium)) { append("Vimana") }
                    withStyle(SpanStyle(color = scheme.outline)) { append("  /  ") }
                    append(title)
                }
            },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (tab in TICKER_TABS && spot != null) {
            val last = Paise(spot.lastPaise)
            val pct = spot.previousClosePaise?.takeIf { it != 0L }?.let { (spot.lastPaise - it) * 100.0 / it }
            Text(
                "HAL " + IndianFormat.price(last) +
                    (pct?.let { "  " + IndianFormat.percent(it) } ?: ""),
                style = MaterialTheme.typography.labelMedium.merge(NumberStyle),
                color = signColor(pct),
            )
        }
    }
}
