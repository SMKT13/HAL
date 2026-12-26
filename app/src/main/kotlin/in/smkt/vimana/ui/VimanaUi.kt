package `in`.smkt.vimana.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import `in`.smkt.vimana.R
import `in`.smkt.vimana.core.ask.AskPage
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.common.LocalShowExtras
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.notifications.NotificationsViewModel
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle

/**
 * The primary destinations, in bar order. The owner approved the 2026-12-15 redesign: Plan became Today (the home
 * screen), Analysis became Market and Signals became Ideas. On 2026-12-26 the owner approved Portfolio becoming Position, Journal getting
 * its own tab, and Ask becoming a button on every screen instead of a tab. Older routes are unchanged. Do not add more without approval.
 */
enum class Tab(val route: String, val label: String, @DrawableRes val icon: Int) {
    PLAN("plan", "Today", R.drawable.ic_today),
    PORTFOLIO("portfolio", "Position", R.drawable.ic_portfolio),
    ANALYSIS("analysis", "Market", R.drawable.ic_analysis),
    SIGNALS("signals", "Ideas", R.drawable.ic_signals),
    JOURNAL("journal", "Journal", R.drawable.ic_journal),
}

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
    // Ask keeps one chat for as long as the app is open, whichever screen it is opened from.
    val appOwner = checkNotNull(LocalViewModelStoreOwner.current)
    var askPage by rememberSaveable { mutableStateOf(AskPage.OTHER) }
    val openAsk = { askPage = askPageOf(route); nav.navigate(ASK) { launchSingleTop = true } }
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
            VimanaTopBar(route, notificationsVm, onBack = { nav.popBackStack() }, onAsk = openAsk,
                onAlerts = { nav.navigate(NOTIFICATIONS) }, onSettings = { nav.navigate(SETTINGS) })
        },
        bottomBar = { if (onTab && !wide) TabBar(tabs, isSelected, goTo) },
    ) { padding ->
        // Consuming the bars' space first lets imePadding add only what the keyboard still covers, for every screen.
        Row(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
        if (onTab && wide) {
            val spot by notificationsVm.spot.collectAsStateWithLifecycle()
            val nifty by notificationsVm.nifty.collectAsStateWithLifecycle()
            TabRail(tabs, isSelected, goTo, spot, nifty)
        }
        Screens(factory, nav, goTo, askPage, appOwner, Modifier.weight(1f))
        }
    }
    }
    }
}

/** The phone's bottom bar. */
@Composable
private fun TabBar(tabs: List<Tab>, isSelected: (Tab) -> Boolean, goTo: (Tab) -> Unit) = Column {
    val scheme = MaterialTheme.colorScheme
    HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
    NavigationBar(containerColor = LocalVimanaColors.current.barFill, tonalElevation = 0.dp) {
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

