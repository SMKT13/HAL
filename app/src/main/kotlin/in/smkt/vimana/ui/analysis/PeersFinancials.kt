package `in`.smkt.vimana.ui.analysis

import androidx.compose.material3.HorizontalDivider
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.theme.NumberStyle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.fundamentals.FinBar
import `in`.smkt.vimana.core.fundamentals.FinMetric
import `in`.smkt.vimana.core.fundamentals.FinPeriod
import `in`.smkt.vimana.core.fundamentals.Financials
import `in`.smkt.vimana.core.fundamentals.FundamentalValue
import `in`.smkt.vimana.core.fundamentals.PeerRow
import `in`.smkt.vimana.core.fundamentals.PeerSort
import `in`.smkt.vimana.core.fundamentals.Peers
import `in`.smkt.vimana.core.fundamentals.Shareholding
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PeersView
import `in`.smkt.vimana.data.db.FundamentalEntity
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import `in`.smkt.vimana.core.market.FinancialsFreshness
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.ui.common.ErrorText
import java.time.LocalDate

private val STAMP = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)
internal val MONTH = DateTimeFormatter.ofPattern("MMM yy")
private const val UNAVAILABLE = "Unavailable"

/** Defence peers. Tap a column heading to sort; tap again to reverse. HAL is highlighted. */
@Composable
internal fun PeersCard(view: PeersView) {
    var by by rememberSaveable { mutableStateOf(PeerSort.YEAR) }
    var desc by rememberSaveable { mutableStateOf(true) }
    val rows = Peers.sort(view.rows, by, desc)
    SectionCard("Defence peers", trailing = view.asOfMillis?.let { "as of ${STAMP.format(Instant.ofEpochMilli(it))}" }) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row {
                PeerSort.entries.forEach { s ->
                    val on = s == by
                    val arrow = if (!on) "" else if (desc) " ↓" else " ↑"
                    Text(
                        s.label.uppercase() + arrow, style = MaterialTheme.typography.labelSmall, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = if (s == PeerSort.SYMBOL) TextAlign.Start else TextAlign.End,
                        modifier = Modifier.width(width(s).dp)
                            .semantics { stateDescription = if (on) (if (desc) "Sorted descending" else "Sorted ascending") else "Not sorted" }
                            .clickable(role = Role.Button, onClickLabel = "Sort by ${s.label}") {
                                if (on) desc = !desc else { by = s; desc = s != PeerSort.SYMBOL }
                            }
                            .padding(vertical = 6.dp),
                    )
                }
            }
            val rule = LocalVimanaColors.current.cardBorder
            val tableWidth = PeerSort.entries.sumOf { width(it) }.dp
            rows.forEach {
                HorizontalDivider(Modifier.width(tableWidth), color = rule)
                PeerLine(it)
            }
        }
        Text(
            "Price and 1D from Upstox quotes. 1Y % = (price − close a year ago) ÷ close a year ago, from Upstox daily candles. " +
                "P/E and ROE from Upstox key ratios. Market cap: Unavailable, as Upstox and NSE give no per-company figure.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PeerLine(r: PeerRow) {
    // HAL's row is tinted in the desk's sky blue.
    val bg = if (r.isHal) LocalVimanaColors.current.info.copy(alpha = HIGHLIGHT) else MaterialTheme.colorScheme.surface.copy(alpha = 0f)
    val cells = cells(r)
    Row(Modifier.background(bg).padding(vertical = 6.dp).semantics(mergeDescendants = true) {}) {
        PeerSort.entries.zip(cells).forEach { (s, v) ->
            Text(
                v ?: UNAVAILABLE, style = MaterialTheme.typography.bodySmall.let { st -> if (v != null && s != PeerSort.SYMBOL) st.merge(NumberStyle) else st },
                fontWeight = if (r.isHal && s == PeerSort.SYMBOL) FontWeight.Bold else FontWeight.Normal,
                color = cellColor(r, s, v == null),
                textAlign = if (s == PeerSort.SYMBOL) TextAlign.Start else TextAlign.End, maxLines = 1,
                modifier = Modifier.width(width(s).dp),
            )
        }
    }
}

private fun cells(r: PeerRow) = listOf(
    r.symbol, r.price?.let { "%,.2f".format(Locale.ROOT, it) }, pct(r.dayPct), pct(r.yearPct),
    r.marketCapCr?.let { "%,.0f cr".format(Locale.ROOT, it) }, r.pe?.let { "%.1f".format(Locale.ROOT, it) }, r.roe?.let { "%.1f".format(Locale.ROOT, it) },
)

@Composable
private fun cellColor(r: PeerRow, s: PeerSort, missing: Boolean) = when {
    missing -> MaterialTheme.colorScheme.onSurfaceVariant
    s == PeerSort.DAY -> signColor(r.dayPct)
    s == PeerSort.YEAR -> signColor(r.yearPct)
    else -> MaterialTheme.colorScheme.onSurface
}

private fun finFormat(m: FinMetric, x: Double) = when (m.unit) {
    "%" -> "%.1f%%".format(Locale.ROOT, x)
    "₹" -> "₹%.2f".format(Locale.ROOT, x)
    else -> "₹%,.0f cr".format(Locale.ROOT, x)
}

private fun width(s: PeerSort) = if (s == PeerSort.SYMBOL) SYMBOL_WIDTH else if (s == PeerSort.MCAP) WIDE else CELL_WIDTH

private fun pct(x: Double?) = x?.let { IndianFormat.percent(it) }

/** Revenue, operating profit, margin, PAT and EPS as bar charts, quarterly or annual, with the stale-quarter warning. */
@Composable
internal fun FinancialsCard(fundamentals: List<FundamentalEntity>) {
    val rows = fundamentals.map { FundamentalValue(it.metric, it.period, it.value) }
    var period by rememberSaveable { mutableStateOf(FinPeriod.QUARTERLY) }
    var metric by rememberSaveable { mutableStateOf(FinMetric.REVENUE) }
    SectionCard("Financials", trailing = "Upstox, consolidated") {
        PillTabs(FinPeriod.entries, period, { it.label }, { period = it })
        FinTable(rows, period, metric) { metric = it }
        val bars = Financials.series(rows, metric, period).takeLast(MAX_BARS)
        if (bars.isEmpty()) {
            val epsQuarterly = metric == FinMetric.EPS && period == FinPeriod.QUARTERLY
            val why = if (epsQuarterly) "EPS is reported annually only. Choose Annual." else "Unavailable: not stored yet."
            Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            BarChart(bars, metric)
        }
        Text(note(metric), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FinancialsFreshness.warning(Financials.latestQuarter(rows), LocalDate.now(IST))?.let {
            ErrorText(it)
        }
    }
}

/**
 * Desk table of every metric for the latest [FIN_COLUMNS] periods, newest on the right. Tap a row to chart that metric.
 * A value Upstox did not give shows a dash; EPS is annual only.
 */
private fun note(m: FinMetric) = when (m) {
    FinMetric.MARGIN -> "Operating margin = operating profit ÷ revenue × 100, worked out by the app for each period."
    FinMetric.OPERATING -> "Operating profit as Upstox reports it. Upstox gives no separate EBITDA figure, so EBITDA is Unavailable."
    FinMetric.EPS -> "Basic EPS in ₹ from the annual statement."
    else -> "In ₹ crore."
}

@Composable
private fun BarChart(bars: List<FinBar>, m: FinMetric) {
    val v = LocalVimanaColors.current
    val axis = MaterialTheme.colorScheme.outlineVariant
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    val fmt = { x: Double -> finFormat(m, x) }
    val desc = bars.joinToString("; ") { "${MONTH.format(it.period)} ${fmt(it.value)}" }
    Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT.dp).semantics { contentDescription = "${m.label}: $desc" }) {
        val hi = maxOf(0.0, bars.maxOf { it.value })
        val lo = minOf(0.0, bars.minOf { it.value })
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(x: Double) = (size.height * (1 - (x - lo) / span)).toFloat()
        val slot = size.width / bars.size
        drawLine(axis, Offset(0f, y(0.0)), Offset(size.width, y(0.0)))
        bars.forEachIndexed { i, b ->
            val top = minOf(y(b.value), y(0.0))
            val h = kotlin.math.abs(y(b.value) - y(0.0))
            drawRect(if (b.value >= 0) v.gain else v.loss, Offset(i * slot + slot * GAP, top), Size(slot * (1 - 2 * GAP), h))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        bars.forEachIndexed { i, b ->
            Text(MONTH.format(b.period), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.weight(1f).clickable(role = Role.Button) { picked = i })
        }
    }
    val sel = picked?.let { bars.getOrNull(it) } ?: bars.last()
    ValueRow("${m.label}, ${MONTH.format(sel.period)}", fmt(sel.value))
}

/** Latest shareholding pattern from Upstox, with the change since the previous quarter. Order book has no permitted source. */
@Composable
internal fun ShareholdingCard(fundamentals: List<FundamentalEntity>) {
    val latest = Shareholding.latest(fundamentals.map { FundamentalValue(it.metric, it.period, it.value) })
    SectionCard("Shareholding and order book") {
        if (latest == null) {
            ValueRow("Shareholding", UNAVAILABLE)
        } else {
            Text("Quarter ending ${MONTH.format(latest.first)} (Upstox), % of shares; change vs previous quarter in points.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            latest.second.forEach { (name, v, ch) ->
                val change = ch?.let { " (" + (if (it >= 0) "+" else "−") + "%.2f)".format(Locale.ROOT, kotlin.math.abs(it)) } ?: ""
                ValueRow(name, "%.2f%%".format(Locale.ROOT, v) + change)
            }
        }
        ValueRow("Order book", UNAVAILABLE)
        Text("No permitted source gives HAL's order book (Upstox and NSE APIs do not). It is not estimated.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val SYMBOL_WIDTH = 96
private const val CELL_WIDTH = 72
private const val WIDE = 96
internal const val HIGHLIGHT = 0.12f
private const val MAX_BARS = 8
private const val CHART_HEIGHT = 140
private const val GAP = 0.15f
