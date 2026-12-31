package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.planning.ActionItem
import `in`.smkt.vimana.core.planning.ActionKind
import `in`.smkt.vimana.core.planning.Severity
import `in`.smkt.vimana.ui.Tab
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRows
import `in`.smkt.vimana.ui.common.SectionHeader
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

private const val SHOWN = 3

/** "Do next": what your positions, plans and rules need from you, most serious first; each opens where to act on it. */
@Composable
internal fun DoNext(items: List<ActionItem>, nav: TodayNav) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(if (items.isEmpty()) DO_NEXT else "$DO_NEXT · ${items.size}")
        if (items.isEmpty()) {
            Text("Nothing needs attention from your positions, plans and rules right now.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val shown = if (all) items else items.take(SHOWN)
        val links = shown.map { a -> Link(a.title, a.detail, titleColor = tone(a)) { openFor(a.kind, nav) } }
        val rest = items.size - SHOWN
        LinkRows(links)
        if (rest > 0) CardAction(onClick = { all = !all }) { Text(if (all) "Show fewer" else "Show $rest more") }
    }
}

private fun openFor(kind: ActionKind, nav: TodayNav) = when (kind) {
    ActionKind.MONTHLY_CAP_HIT, ActionKind.MONTHLY_CAP_NEAR, ActionKind.CLOSE_EXIT -> nav.onRecovery()
    ActionKind.UNPRICED, ActionKind.STALE_PRICE -> nav.onTab(Tab.ANALYSIS)
    ActionKind.NEAR_STOP, ActionKind.NEAR_TARGET -> nav.onTool(PositionTool.PLANS)
    else -> nav.onTab(Tab.PORTFOLIO)
}

/** Red for what breaks a rule or is at its stop, amber for a warning, green at a target; plain for the rest. */
@Composable
private fun tone(a: ActionItem): Color? {
    val colors = LocalVimanaColors.current
    return when {
        a.kind == ActionKind.NEAR_TARGET -> colors.gain
        a.severity == Severity.ALERT -> colors.loss
        a.severity == Severity.WARN -> colors.warning
        else -> null
    }
}

internal const val DO_NEXT = "Do next"
