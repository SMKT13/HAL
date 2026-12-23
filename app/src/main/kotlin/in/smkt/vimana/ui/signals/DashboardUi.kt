package `in`.smkt.vimana.ui.signals

import `in`.smkt.vimana.ui.common.PillTabs
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import `in`.smkt.vimana.ui.theme.NumberStyle
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.common.KpiTile
import `in`.smkt.vimana.ui.common.KpiGrid
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.signals.Dashboard
import `in`.smkt.vimana.core.signals.DashboardFilter
import `in`.smkt.vimana.core.signals.KindFilter
import `in`.smkt.vimana.core.signals.LabResult
import `in`.smkt.vimana.core.signals.LiveRule
import `in`.smkt.vimana.core.signals.Metric
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.Period
import `in`.smkt.vimana.core.signals.Scorecard
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.signals.SignalSource
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.time.LocalDate
import java.util.Locale

/** Dashboard state and callbacks. */
internal class DashboardUi(val filter: DashboardFilter, val onFilter: (DashboardFilter) -> Unit, val today: LocalDate = LocalDate.now(IST))

/** Lab state and callbacks. */

@Composable
internal fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
internal fun DashboardCard(ledger: List<ScoredSignal>, ui: DashboardUi, events: Map<LocalDate, List<String>>) {
    val f = ui.filter
    val items = Dashboard.filter(ledger, f, ui.today)
    val sc = Scorecard.of(items)
    SectionCard("Tracker dashboard", trailing = "Tap for formula") {
        Chips {
            FilterChip(f.source == null, { ui.onFilter(f.copy(source = null)) }, label = { Text("All modes") })
            SignalSource.entries.forEach { m -> FilterChip(f.source == m, { ui.onFilter(f.copy(source = m)) }, label = { Text(m.label) }) }
        }
        // Desk segmented controls for the short choices; the longer mode list above stays a scrolling row of chips.
        PillTabs(KindFilter.entries, f.kind, { it.label }, { ui.onFilter(f.copy(kind = it)) })
        PillTabs(Period.entries, f.period, { it.label }, { ui.onFilter(f.copy(period = it)) })
        val versions = Dashboard.rules(ledger)
        if (versions.size > 1) {
            Chips {
                FilterChip(f.rules == null, { ui.onFilter(f.copy(rules = null)) }, label = { Text("All rules") })
                versions.forEach { v -> FilterChip(f.rules == v, { ui.onFilter(f.copy(rules = v)) }, label = { Text(v) }) }
            }
        }
        DashboardTiles(sc)
        Text("${items.size} ${if (items.size == 1) "idea" else "ideas"}, ${sc.trades} closed. " +
            "The paper test at the top counts one morning idea a day, not every idea here.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Dashboard.metrics(sc).forEach { MetricRow(it) }
        val onEvents = items.filter { it.outcome is Outcome.Closed && it.signal.issuedAt.atZone(IST).toLocalDate() in events }
        if (onEvents.isNotEmpty()) {
            val ev = Scorecard.of(onEvents)
            ValueRow("On possible event days", "${ev.trades} · ${money(ev)}", pnlColor(ev.net))
        }
        RegimeRows(items)
    }
}

/** Desk tiles over the dashboard rows: net after charges, win rate, how often the entry triggered, and scored so far. */
@Composable
private fun DashboardTiles(sc: Scorecard) {
    val rs = { p: `in`.smkt.vimana.core.money.Paise -> IndianFormat.rupees(p, showPaise = false) }
    val offered = sc.triggered + sc.expiredUntriggered
    KpiGrid(listOf(
        { m ->
            KpiTile("Net after charges", money(sc), m, valueColor = pnlColor(sc.net),
                sub = if (sc.fees.value != 0L || sc.slippage.value != 0L) "Gross ${IndianFormat.rupees(sc.gross, showPaise = false, signed = true)} · " +
                    "costs ${rs(sc.fees + sc.slippage)}" else null)
        },
        { m -> KpiTile("Win rate", sc.winRate?.let { pct(it) }, m, sub = "${sc.wins} won · ${sc.losses} lost") },
        { m -> KpiTile("Entry triggered", sc.triggerRate?.let { pct(it) }, m, sub = if (offered > 0) "${sc.triggered} of $offered ideas" else null) },
        { m -> KpiTile("Scored", "${sc.trades}", m, sub = "All ideas in this view") },
    ))
}

@Composable
internal fun MetricRow(m: Metric) {
    var open by rememberSaveable(m.label) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show formula") { open = !open }) {
        LabelValue(
            label = { Text(m.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            value = {
                Text(m.value ?: "—", style = MaterialTheme.typography.bodyMedium,
                    color = m.sign?.let { pnlColor(it) } ?: MaterialTheme.colorScheme.onSurface)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (open) Text(m.formula, style = MaterialTheme.typography.bodySmall)
    }
}

/** Pre-market vs Live vs Post-market side by side, honouring the kind, period and rule filters. */
@Composable
internal fun CompareCard(ledger: List<ScoredSignal>, ui: DashboardUi) {
    val items = Dashboard.filter(ledger, ui.filter.copy(source = null), ui.today)
    val by = Dashboard.byMode(items)
    SectionCard("Pre vs live vs post", trailing = "${ui.filter.kind.label} · ${ui.filter.period.label}") {
        // Short column names: five columns share a narrow phone.
        TableRow("", by.keys.map { shortName(it) }, header = true)
        TableRow("Closed", by.values.map { it.trades.toString() })
        TableRow("Win : loss", by.values.map { "${it.wins}:${it.losses}" })
        TableRow("Win rate", by.values.map { s -> s.winRate?.let { pct(it) } ?: "—" })
        TableRow("Avg R", by.values.map { s -> s.averageR?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "—" })
        TableRow("PF", by.values.map { s -> s.profitFactor?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "—" })
        TableRow("Net", by.values.map { money(it) })
        TableRow("Trigger", by.values.map { s -> s.triggerRate?.let { pct(it) } ?: "—" })
        val liveScored = by.getValue(SignalSource.LIVE).trades
        Text("PRE pre-market, POST post-market, OWN your own ideas. Live stays paper until ${LiveRule.PAPER_UNTIL} are scored ($liveScored so far). " +
            "Same formulas as the dashboard; tap a dashboard row to see them.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TableRow(label: String, cells: List<String>, header: Boolean = false) {
    // Desk table: small caps header, figures in mono, a thin rule under every row.
    val style = if (header) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    val cellStyle = if (header) style else style.merge(NumberStyle)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(LABEL_WIDTH.dp))
        cells.forEach {
            Text(it, style = cellStyle, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(1f),
                color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize))
        }
    }
    HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
}

private fun shortName(source: SignalSource) = when (source) {
    SignalSource.PRE_MARKET -> "PRE"
    SignalSource.LIVE -> "LIVE"
    SignalSource.POST_MARKET_DRAFT -> "POST"
    SignalSource.AI -> "AI"
    SignalSource.MANUAL -> "OWN"
}

private fun money(s: Scorecard) = IndianFormat.rupees(s.net, showPaise = false, signed = true)

private const val LABEL_WIDTH = 72
