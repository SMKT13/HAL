package `in`.smkt.vimana.ui.signals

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
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.time.LocalDate
import java.util.Locale

/** Dashboard state and callbacks. */
internal class DashboardUi(val filter: DashboardFilter, val onFilter: (DashboardFilter) -> Unit, val today: LocalDate = LocalDate.now(IST))

/** Lab state and callbacks. */
internal class LabUi(val result: LabResult?, val running: Boolean, val run: (Period) -> Unit)

@Composable
private fun Chips(content: @Composable () -> Unit) {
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
        Chips { KindFilter.entries.forEach { k -> FilterChip(f.kind == k, { ui.onFilter(f.copy(kind = k)) }, label = { Text(k.label) }) } }
        Chips { Period.entries.forEach { p -> FilterChip(f.period == p, { ui.onFilter(f.copy(period = p)) }, label = { Text(p.label) }) } }
        val versions = Dashboard.rules(ledger)
        if (versions.size > 1) {
            Chips {
                FilterChip(f.rules == null, { ui.onFilter(f.copy(rules = null)) }, label = { Text("All rules") })
                versions.forEach { v -> FilterChip(f.rules == v, { ui.onFilter(f.copy(rules = v)) }, label = { Text(v) }) }
            }
        }
        Text("${items.size} ideas, ${sc.trades} closed. Too few to judge before 60 sessions.",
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

@Composable
internal fun MetricRow(m: Metric) {
    var open by rememberSaveable(m.label) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show formula") { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(m.value ?: "—", style = MaterialTheme.typography.bodyMedium,
                color = m.sign?.let { pnlColor(it) } ?: MaterialTheme.colorScheme.onSurface)
        }
        if (open) Text(m.formula, style = MaterialTheme.typography.bodySmall)
    }
}

/** Pre-market vs Live vs Post-market side by side, honouring the kind, period and rule filters. */
@Composable
internal fun CompareCard(ledger: List<ScoredSignal>, ui: DashboardUi) {
    val items = Dashboard.filter(ledger, ui.filter.copy(source = null), ui.today)
    val by = Dashboard.byMode(items)
    SectionCard("Pre vs Live vs Post", trailing = "${ui.filter.kind.label} · ${ui.filter.period.label}") {
        TableRow("", by.keys.map { if (it == SignalSource.LIVE) "Live" else it.label }, header = true)
        TableRow("Closed", by.values.map { it.trades.toString() })
        TableRow("Win : loss", by.values.map { "${it.wins}:${it.losses}" })
        TableRow("Win rate", by.values.map { s -> s.winRate?.let { pct(it) } ?: "—" })
        TableRow("Avg R", by.values.map { s -> s.averageR?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "—" })
        TableRow("PF", by.values.map { s -> s.profitFactor?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "—" })
        TableRow("Net", by.values.map { money(it) })
        TableRow("Trigger", by.values.map { s -> s.triggerRate?.let { pct(it) } ?: "—" })
        val liveScored = by.getValue(SignalSource.LIVE).trades
        Text("Live stays paper until ${LiveRule.PAPER_UNTIL} are scored ($liveScored so far). " +
            "Same formulas as the dashboard; tap a dashboard row to see them.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TableRow(label: String, cells: List<String>, header: Boolean = false) {
    val style = if (header) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(LABEL_WIDTH.dp))
        cells.forEach { Text(it, style = style, textAlign = TextAlign.End, modifier = Modifier.weight(1f)) }
    }
}

@Composable
internal fun LabCard(ui: LabUi) {
    var period by rememberSaveable { mutableStateOf(Period.D90) }
    SectionCard("Backtest lab", trailing = "replay, not the forward test") {
        Text("Replays today's rule day by day on stored history, using only data available before each morning, with NSE charges and " +
            "slippage. Results are never added to the ledger. Options are not replayed (past option prices are not stored).",
            style = MaterialTheme.typography.bodySmall)
        Chips { Period.entries.filter { it != Period.ALL }.forEach { p -> FilterChip(period == p, { period = p }, label = { Text(p.label) }) } }
        if (period == Period.D180 || period == Period.Y1) {
            Text("Spot proxy: 180D and 1Y use HAL share prices in place of the future (no futures premium, no rollover), sized as 1 lot. " +
                "The first run downloads about a year of one-minute history.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        androidx.compose.material3.OutlinedButton(onClick = { ui.run(period) }, enabled = !ui.running) {
            Text(if (ui.running) "Loading data and replaying…" else "Run ${period.label}")
        }
        val r = ui.result ?: return@SectionCard
        val sc = Scorecard.of(r.replay.items)
        val from = r.replay.from
        val to = r.replay.to
        ValueRow("Result for", "${r.period.label}${if (r.spotProxy) " · spot proxy" else " · HAL future"} · rule ${r.replay.rules.id}")
        ValueRow("Period", if (from == null || to == null) null else "${from.format(DAY)} – ${to.format(DAY)}")
        r.coverageNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        ValueRow("Sessions / no-trade days", "${r.replay.sessions} / ${r.replay.noTradeDays}")
        Dashboard.metrics(sc).forEach { MetricRow(it) }
        RegimeRows(r.replay.items)
    }
}

private fun money(s: Scorecard) = IndianFormat.rupees(s.net, showPaise = false, signed = true)

private const val LABEL_WIDTH = 72
