package `in`.smkt.vimana.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.smkt.vimana.R
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.analysis.MarketTopic
import `in`.smkt.vimana.ui.notifications.NotificationsViewModel
import `in`.smkt.vimana.ui.portfolio.JournalPage
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.ui.settings.SettingsPage
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle

/** Title on the left; Ask on every screen but Ask itself, then alerts and settings on the tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VimanaTopBar(
    route: String?, vm: NotificationsViewModel, onBack: () -> Unit, onAsk: () -> Unit, onAlerts: () -> Unit, onSettings: () -> Unit,
) {
    val onTab = Tab.entries.any { it.route == route }
    Column {
        TopAppBar(
            title = {
                val spot by vm.spot.collectAsStateWithLifecycle()
                TopTitle(route, spot)
            },
            navigationIcon = {
                if (!onTab && route != null) IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                }
            },
            actions = {
                if (route != null && route != ASK) AskButton(withText = onTab, onClick = onAsk)
                if (onTab) {
                    AlertsButton(vm, onAlerts)
                    BarAction(onClick = onSettings) { Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings") }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = LocalVimanaColors.current.barFill),
        )
        HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
    }
}

@Composable
private fun AlertsButton(vm: NotificationsViewModel, onClick: () -> Unit) {
    val unread by vm.unread.collectAsStateWithLifecycle()
    BarAction(onClick = onClick) {
        BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else "$unread") } }) {
            Icon(painterResource(R.drawable.ic_notifications),
                contentDescription = if (unread > 0) "Notifications, $unread new" else "Notifications")
        }
    }
}

/** Tabs whose title carries the small HAL price; Today and Market show the price themselves. */
private val TICKER_TABS = setOf<Tab?>(Tab.PORTFOLIO, Tab.SIGNALS)

/** Ask, in the top bar of every screen: with its name on the tabs, as an icon on the pages under them. */
@Composable
private fun AskButton(withText: Boolean, onClick: () -> Unit) {
    if (!withText) {
        BarAction(onClick) { Icon(painterResource(R.drawable.ic_ask), contentDescription = "Ask", modifier = Modifier.size(20.dp)) }
        return
    }
    Box(Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            Modifier.height(36.dp).border(1.dp, LocalVimanaColors.current.cardBorder, MaterialTheme.shapes.small).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(painterResource(R.drawable.ic_ask), contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Ask", style = MaterialTheme.typography.labelLarge)
        }
    }
}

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
 * The screen's name, with a small HAL price under it on Position and Ideas (Today and Market show the price themselves).
 * TalkBack reads it as a heading; it is not exposed as text, so it is never a second match for the tab of the same name.
 */
@Composable
private fun TopTitle(route: String?, spot: QuoteEntity?) {
    val tab = Tab.entries.firstOrNull { it.route == route }
    val title = titleOf(route)
    Column {
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clearAndSetSemantics { contentDescription = title; heading() })
        if (tab == Tab.JOURNAL) Text("After charges", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

private fun titleOf(route: String?): String = when (route) {
    SETTINGS -> "Settings"
    NOTIFICATIONS -> "Alerts"
    ASK -> "Ask"
    RECOVERY -> "Your HAL story"
    else -> Tab.entries.firstOrNull { it.route == route }?.label ?: PositionTool.entries.firstOrNull { it.route == route }?.title
        ?: JournalPage.entries.firstOrNull { it.route == route }?.title
        ?: MarketTopic.entries.firstOrNull { it.route == route }?.title
        ?: SettingsPage.entries.firstOrNull { it.route == route }?.title ?: "Vimana"
}
