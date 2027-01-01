package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.PositionValuation
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.PlanView
import `in`.smkt.vimana.data.PlansState
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.GradientButton
import `in`.smkt.vimana.ui.common.KpiGrid
import `in`.smkt.vimana.ui.common.KpiTile
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.LinkRows
import `in`.smkt.vimana.ui.common.MISSING
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.RollingText
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.SectionHeader
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.missing
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.util.Locale

/** The open position on one page: result, price ladder, holdings, exit, and the tools one tap away (1.16.0). */
internal fun LazyListScope.openPosition(
    p: PortfolioState, plans: PlansState?, trend: TrendSignal?, close: CloseExit?, onOpenTool: (PositionTool) -> Unit, actions: OpenActions,
) {
    item { ResultHeader(p, actions.onAdd) }
    if (p.expiredOpen.isNotEmpty()) item { ExpiredCard(p.expiredOpen, actions.onSettle) }
    if (p.legs.isNotEmpty()) item { LadderCard(p, trend) }
    item { SectionHeader("Holdings", action = "Import CSV", onAction = actions.onImport) }
    item { HoldingsCard(p, plans?.plans.orEmpty(), actions.position) }
    item {
        val links = exitLinks(p, plans?.plans.orEmpty(), trend, close.takeIf { p.legs.isNotEmpty() }, onOpenTool, actions.onSetLevel)
        if (links.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(if (p.legs.isEmpty()) "When to enter" else "Your exit")
            LinkRows(links)
        }
    }
    toolGroups(p, plans, onOpenTool).forEach { (title, links) ->
        item { SectionHeader(title) }
        item { LinkRows(links) }
    }
}

/** Open P&L and the last session's move, with the button to add a trade beside them, or under them on a narrow phone. */
@Composable
private fun ResultHeader(p: PortfolioState, onAdd: () -> Unit) {
    val s = p.summary
    // With a missing price the total is unknown: show the priced positions only, clearly labelled.
    val shown = s.openPnl ?: s.pricedOpenPnl.takeIf { s.pricedCount > 0 }
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LabelValue(
            label = {
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Text("Open P&L", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    RollingText(shown?.value, shown?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: MISSING,
                        style = MaterialTheme.typography.headlineMedium.merge(NumberStyle), fontWeight = FontWeight.SemiBold,
                        color = if (shown == null) MaterialTheme.colorScheme.onSurfaceVariant else pnlColor(shown),
                        modifier = Modifier.missing(shown == null))
                    s.todayPnl?.takeIf { s.valuations.isNotEmpty() }?.let { t ->
                        val day = MarketCalendar.dayWord(p.pnlDay ?: p.today, p.today)
                        Text(IndianFormat.rupees(t, showPaise = false, signed = true) + " $day",
                            style = MaterialTheme.typography.labelLarge.merge(NumberStyle), color = pnlColor(t))
                    }
                }
            },
            value = { GradientButton("Add trade", onClick = onAdd, leading = "+") },
            modifier = Modifier.fillMaxWidth(),
            lineGap = 10.dp,
        )
        if (s.openPnl == null && s.valuations.isNotEmpty()) {
            Text(
                if (s.pricedCount > 0) "On ${s.pricedCount} of ${s.valuations.size} positions · ${s.valuations.size - s.pricedCount} without a price"
                else "No prices yet for open positions",
                style = MaterialTheme.typography.labelMedium, color = LocalVimanaColors.current.stale,
            )
        }
        if (s.issues.isNotEmpty()) Note("Ledger warnings: " + s.issues.joinToString("; ") { "#${it.txnId}: ${it.message}" })
    }
}

@Composable
private fun HoldingsCard(p: PortfolioState, plans: List<PlanView>, actions: PositionActions) {
    VimanaCard {
        if (p.summary.valuations.isEmpty()) {
            EmptyState("No open positions", "Add a trade, or import a CSV. Every figure is worked out from your trades.")
            return@VimanaCard
        }
        var open by rememberSaveable { mutableStateOf<String?>(null) }
        // Futures and shares first: they carry the risk, and the options protect them.
        p.summary.valuations.sortedBy { it.position.instrument.type.isOption }.forEachIndexed { i, v ->
            if (i > 0) HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
            val key = v.position.instrument.key
            val isOpen = open == key
            HoldingRow(v, isOpen) { open = if (isOpen) null else key }
            ExpandArea(isOpen) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${kotlin.math.abs(v.position.netQty)} qty · ${v.position.instrument.label}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LegLine(p, key)
                    if (v.position.openCharges.value != 0L) {
                        Text("Charges ${rs(v.position.openCharges)}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    PositionExpanded(v.position, v.price, p.legs.firstOrNull { it.position.instrument.key == key }?.delta,
                        planFor(v.position, plans), p.today, actions)
                }
            }
        }
    }
}

/** One holding: what it is and what it cost, with its result and price now; tapping it shows its plan and actions. */
@Composable
private fun HoldingRow(v: PositionValuation, isOpen: Boolean, onToggle: () -> Unit) {
    val colors = LocalVimanaColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val pos = v.position
    Row(
        Modifier.fillMaxWidth().expandToggle(isOpen, onToggle).semantics(mergeDescendants = true) {}
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!pos.isLong) Pill("Short", colors.loss, colors.lossSoft)
                Text(plainName(pos.instrument), style = MaterialTheme.typography.titleSmall)
            }
            Text("${sizeText(pos.instrument, pos.netQty)} ${if (pos.isLong) "bought" else "sold"} at " +
                "%,.2f".format(Locale.ROOT, pos.avgPriceRupees ?: 0.0), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(v.unrealisedGross?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: "Unpriced",
                style = MaterialTheme.typography.titleSmall.merge(NumberStyle),
                color = if (v.unrealisedGross == null) colors.stale else pnlColor(v.unrealisedGross))
            Text("now ${px(v.price) ?: "–"}", style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = muted)
        }
        Text("⌄", style = MaterialTheme.typography.titleMedium, color = muted,
            modifier = Modifier.graphicsLayer { rotationZ = if (isOpen) HALF_TURN else 0f }.clearAndSetSemantics {})
    }
}

/** The book's totals: legs, delta, premium, realised and net, hedge and the worst expiry outcome. */
@Composable
internal fun TotalsCard(p: PortfolioState) = SectionCard("Totals") {
    val s = p.summary
    val warn = LocalVimanaColors.current.warning
    val signedRs = { x: Paise -> IndianFormat.rupees(x, showPaise = false, signed = true) }
    KpiGrid(buildList {
        if (s.valuations.isNotEmpty()) {
            add { m -> KpiTile("Open legs", "${s.valuations.size}", m, "${s.valuations.sumOf { kotlin.math.abs(it.position.netQty) }} gross qty") }
            add { m ->
                val notional = p.netDelta?.let { d -> p.underlyingPrice?.let { u -> notionalText(d, u) } }
                KpiTile("Net delta", deltaText(p.netDelta)?.let { "$it units" }, m, notional)
            }
        }
        add { m -> KpiTile("Invested premium", rs(s.investedPremium), m) }
        add { m -> KpiTile("Lifetime realised", signedRs(s.lifetimeRealised), m, valueColor = pnlColor(s.lifetimeRealised)) }
        add { m -> KpiTile("Lifetime net", s.lifetimeNet?.let(signedRs), m, valueColor = s.lifetimeNet?.let { pnlColor(it) }) }
        p.hedge?.let { h ->
            add { m -> KpiTile("Hedge coverage", h.coveragePct?.let { "%.0f%%".format(Locale.ROOT, it) } ?: "No exposure", m, h.gap?.let(::gapShort), warn) }
            add { m -> KpiTile("Max expiry loss", bound(h.maxExpiryLoss), m, h.gap?.let(::gapShort), warn) }
        }
    })
    if (s.unpricedInstruments.isNotEmpty()) Note("Lifetime net and hedge values need every price; they show — until prices arrive.")
}

private const val HALF_TURN = 180f
