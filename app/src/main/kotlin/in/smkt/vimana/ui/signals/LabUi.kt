package `in`.smkt.vimana.ui.signals

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.Dashboard
import `in`.smkt.vimana.core.signals.EquityPoint
import `in`.smkt.vimana.core.signals.LabInterval
import `in`.smkt.vimana.core.signals.LabResult
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.Period
import `in`.smkt.vimana.core.signals.Scorecard
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

/** Lab state. [error] is the inline message for invalid Custom dates or a failed download. */
internal class LabUi(
    val result: LabResult?,
    val running: Boolean,
    val error: String? = null,
    val runCustom: (String, String, LabInterval) -> Unit = { _, _, _ -> },
    val run: (Period, LabInterval) -> Unit,
)

@Composable
internal fun LabCard(ui: LabUi) {
    var period by rememberSaveable { mutableStateOf<Period?>(Period.D90) }
    var interval by rememberSaveable { mutableStateOf(LabInterval.M1) }
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    SectionCard("Backtest lab", trailing = "replay, not the forward test") {
        Text("Replays today's rule day by day on stored history, using only data available before each morning, with NSE charges and " +
            "slippage. Results are never added to the ledger. Options are not replayed (past option prices are not stored).",
            style = MaterialTheme.typography.bodySmall)
        Chips {
            Period.entries.filter { it != Period.ALL }.forEach { p -> FilterChip(period == p, { period = p }, label = { Text(p.label) }) }
            FilterChip(period == null, { period = null }, label = { Text("Custom") })
        }
        Chips { LabInterval.entries.forEach { i -> FilterChip(interval == i, { interval = i }, label = { Text(i.label) }) } }
        if (period == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(from, { from = it }, Modifier.weight(1f), label = { Text("From (YYYY-MM-DD)") }, singleLine = true,
                    isError = ui.error != null)
                OutlinedTextField(to, { to = it }, Modifier.weight(1f), label = { Text("To (YYYY-MM-DD)") }, singleLine = true,
                    isError = ui.error != null)
            }
        }
        ui.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Text(note(period, interval), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val p = period
        OutlinedButton(onClick = { if (p == null) ui.runCustom(from, to, interval) else ui.run(p, interval) }, enabled = !ui.running) {
            Text(if (ui.running) "Loading data and replaying…" else "Run ${p?.label ?: "custom range"}")
        }
        ui.result?.let { LabResultView(it) }
    }
}

private fun note(p: Period?, i: LabInterval): String {
    val proxy = p == Period.D180 || p == Period.Y1
    val bars = when (i) {
        LabInterval.M1 -> "One-minute candles."
        LabInterval.M30 -> "30-minute candles from Upstox: a stop and Target 2 inside one candle is marked Ambiguous more often."
        LabInterval.D1 -> "Daily candles, placed at the 09:15 open: coarse, many trades end Ambiguous."
    }
    val proxyNote = if (proxy) " Spot proxy: HAL share prices stand in for the future (no futures premium, no rollover), sized as 1 lot." else
        if (p == null) " Windows starting more than 90 days ago use the spot proxy. Up to 400 days." else ""
    return bars + proxyNote
}

@Composable
private fun LabResultView(r: LabResult) {
    val sc = Scorecard.of(r.replay.items)
    val from = r.replay.from
    val to = r.replay.to
    ValueRow("Result for", "${r.label} · ${r.interval.label}${if (r.spotProxy) " · spot proxy" else " · HAL future"} · rule ${r.replay.rules.id}")
    ValueRow("Period", if (from == null || to == null) null else "${from.format(DAY)} – ${to.format(DAY)}")
    r.coverageNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    ValueRow("Sessions / no-trade days", "${r.replay.sessions} / ${r.replay.noTradeDays}")
    Dashboard.metrics(sc).forEach { MetricRow(it) }
    EquityChart(r.equity)
    RegimeRows(r.replay.items)
    TradeLog(r.replay.items)
}

/** Running net P&L (line) and drawdown from the peak (shaded below zero), one point per closed trade. */
@Composable
internal fun EquityChart(points: List<EquityPoint>) {
    if (points.isEmpty()) return
    val v = LocalVimanaColors.current
    val line = MaterialTheme.colorScheme.primary
    val dd = v.loss.copy(alpha = DD_ALPHA)
    val axis = MaterialTheme.colorScheme.outlineVariant
    val last = points.last()
    val worst = points.maxOf { it.drawdown.value }
    Text("Equity curve and drawdown", style = MaterialTheme.typography.titleSmall)
    Canvas(
        Modifier.fillMaxWidth().height(CHART_HEIGHT.dp).semantics {
            contentDescription = "Equity curve over ${points.size} closed trades, ending at ${rs(last.cumulative)}. " +
                "Largest drawdown ${rs(Paise(-worst))}."
        },
    ) {
        val values = points.map { it.cumulative.value } + points.map { -it.drawdown.value } + 0L
        val hi = values.max().toFloat()
        val lo = values.min().toFloat()
        val span = (hi - lo).takeIf { it > 0f } ?: 1f
        fun y(x: Long) = size.height * (1f - (x - lo) / span)
        val step = if (points.size > 1) size.width / (points.size - 1) else size.width
        drawLine(axis, Offset(0f, y(0)), Offset(size.width, y(0)))
        val ddPath = Path().apply {
            moveTo(0f, y(0))
            points.forEachIndexed { i, p -> lineTo(i * step, y(-p.drawdown.value)) }
            lineTo((points.size - 1) * step, y(0)); close()
        }
        drawPath(ddPath, dd)
        val eq = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(0f, y(p.cumulative.value)) else lineTo(i * step, y(p.cumulative.value)) } }
        drawPath(eq, line, style = Stroke(width = STROKE.dp.toPx()))
    }
    Text("Line: cumulative net P&L after each closed trade. Shaded: drawdown = running peak − cumulative (peak starts at ₹0).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Every replayed idea, newest first, in a scrollable box. */
@Composable
private fun TradeLog(items: List<ScoredSignal>) {
    if (items.isEmpty()) return
    Text("Trade log (${items.size})", style = MaterialTheme.typography.titleSmall)
    Column(Modifier.fillMaxWidth().heightIn(max = LOG_HEIGHT.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.sortedByDescending { it.signal.issuedAt }.forEach { s ->
            val day = s.signal.issuedAt.atZone(IST).toLocalDate().format(DAY)
            val o = s.outcome
            val text = when (o) {
                is Outcome.Closed -> "$day · ${IndianFormat.price(o.entryPrice)} → ${IndianFormat.price(o.exitPrice)} · ${o.reason.label} · " +
                    "${rs(o.net)} · ${"%.2f".format(o.r)}R"
                is Outcome.Ambiguous -> "$day · entry ${IndianFormat.price(o.entryPrice)} · ambiguous"
                else -> "$day · ${status(o)}"
            }
            val color = (o as? Outcome.Closed)?.let { pnlColor(it.net) } ?: MaterialTheme.colorScheme.onSurfaceVariant
            Text(text, style = MaterialTheme.typography.bodySmall, color = color)
        }
    }
}

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false, signed = true)

private const val CHART_HEIGHT = 140
private const val LOG_HEIGHT = 260
private const val STROKE = 2
private const val DD_ALPHA = 0.25f
