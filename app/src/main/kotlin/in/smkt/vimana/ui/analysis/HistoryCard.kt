package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.core.analysis.MonthReturn
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.analysis.VersusIndex
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal const val HISTORY_TITLE = "Price history"

/**
 * HAL's longer history from the stored daily bars: how far below its closing high, every fall over 15% and how long
 * it took to recover, each year, and monthly returns. Display only; arithmetic on stored closes.
 */
@Composable
internal fun HistoryCard(h: PriceHistory?, versus: VersusIndex? = null, ranges: MoveRanges? = null) {
    SectionCard(HISTORY_TITLE, trailing = h?.let { "since ${it.from.format(MON_YEAR)}" }) {
        if (h == null) {
            Note("Needs about a year of daily prices. They load with the next refresh on a trading day.")
            return@SectionCard
        }
        val v = LocalVimanaColors.current
        val moves = ranges ?: remember(h) { MoveRanges.of(h) }
        StatGrid(buildList {
            add { m -> StatTile("Below closing high", pct(h.fromHighPct), m, sub = "High ${rs(h.closingHigh)} on ${h.closingHighDate.format(D)}") }
            add { m -> StatTile("Deepest fall", pct(h.deepestFallPct), m, valueColor = v.loss) }
            add { m -> StatTile("Typical day", moves.day.medianPct?.let { "±%.1f%%".format(Locale.ROOT, it) }, m,
                sub = moves.atr14?.let { "14-day ATR ${rs(it)}" }) }
            add { m -> StatTile("Typical month", moves.month.medianPct?.let { "±%.1f%%".format(Locale.ROOT, it) }, m, sub = "21 sessions") }
        })
        FallsTable(h)
        YearsTable(h)
        versus?.let { NiftyTable(it) }
        MonthGrid(h.months)
        Note(
            "From ${h.bars.size} stored daily closes, ${h.from.format(D)} to ${h.to.format(D)}. Price only, dividends not included." +
                if (h.splitAdjusted) " Prices before the Sep 2023 split are halved so the series is comparable." else "",
        )
    }
}

@Composable
private fun FallsTable(h: PriceHistory) {
    Text("Falls deeper than ${PriceHistory.FALL_THRESHOLD_PCT.toInt()}% from a closing high", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (h.falls.isEmpty()) { Note("None in the stored period."); return }
    val v = LocalVimanaColors.current
    Table(
        header = listOf("Peak", "Bottom", "Fall", "Back"),
        rows = h.falls.reversed().map { f ->
            listOf(
                Cell(f.peakDate.format(MON_YEAR)), Cell(f.troughDate.format(MON_YEAR)), Cell(pct(f.depthPct), v.loss),
                Cell(f.sessionsToRecover?.let { if (it == 1) "1 day" else "$it days" } ?: "Not yet"),
            )
        },
    )
}

@Composable
private fun YearsTable(h: PriceHistory) {
    Text("Year by year", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val v = LocalVimanaColors.current
    Table(
        header = listOf("Year", "Return", "Max fall", "Vol"),
        rows = h.years.reversed().map { y ->
            val partial = y.year == h.from.year || y.year == h.to.year
            listOf(
                Cell(if (partial) "${y.year}*" else "${y.year}"), Cell(pct(y.returnPct), if (y.returnPct >= 0) v.gain else v.loss),
                Cell(pct(y.worstFallPct)), Cell(y.volatilityPct?.let { "%.0f%%".format(Locale.ROOT, it) } ?: "—"),
            )
        },
    )
    Note(
        "* Part year. Max fall is the deepest drop from a closing high within the year. " +
            "Vol is volatility, the yearly spread of daily changes: higher means bigger swings.",
    )
}

/** HAL against Nifty 50, last year and the whole shared period, for judging how far a Nifty hedge covers HAL. */
@Composable
private fun NiftyTable(vs: VersusIndex) {
    Text("Against Nifty 50", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val v = LocalVimanaColors.current
    val cols = listOfNotNull(vs.lastYear, vs.all)
    fun signed(x: Double) = Cell(pct(x), if (x >= 0) v.gain else v.loss)
    fun num(x: Double?) = Cell(x?.let { "%.2f".format(Locale.ROOT, it).replace("-", IndianFormat.MINUS) } ?: "—")
    Table(
        header = listOf("") + cols.map { if (it === vs.lastYear) "Last year" else "Since ${it.from.format(MON_YEAR)}" },
        rows = listOf(
            listOf(Cell("HAL")) + cols.map { signed(it.stockPct) },
            listOf(Cell("Nifty 50")) + cols.map { signed(it.indexPct) },
            listOf(Cell("Beta")) + cols.map { num(it.beta) },
            listOf(Cell("Correlation")) + cols.map { num(it.correlation) },
            listOf(Cell("Nifty down >1%")) + cols.map { Cell("${it.indexDownDays} days") },
            listOf(Cell("HAL those days")) + cols.map { c -> c.stockOnDownDaysPct?.let { signed(it) } ?: Cell("—") },
            listOf(Cell("HAL also fell")) + cols.map { c -> Cell(c.stockFellOnDownDaysPct?.let { "%.0f%% of them".format(Locale.ROOT, it) } ?: "—") },
        ),
    )
    val ref = vs.lastYear ?: vs.all
    val b = ref.beta
    val r = ref.correlation
    if (b != null && r != null) {
        Note(
            "Beta ${"%.2f".format(Locale.ROOT, b)}: on a day Nifty moves 1%, HAL has moved about ${"%.1f".format(Locale.ROOT, b)}% on " +
                "average. Correlation ${"%.2f".format(Locale.ROOT, r)} means Nifty explains about ${"%.0f".format(Locale.ROOT, r * r * PCT)}% " +
                "of HAL's daily moves, so a Nifty hedge covers market falls but not HAL's own news.",
        )
    }
}

/** Months as a grid, newest year on top; green up, red down, stronger colour for bigger moves. */
@Composable
private fun MonthGrid(months: List<MonthReturn>) {
    if (months.isEmpty()) return
    Text("Monthly returns", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val v = LocalVimanaColors.current
    val max = months.maxOf { abs(it.returnPct) }.coerceAtLeast(1.0)
    val byMonth = months.associateBy { it.month }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.width(37.dp))
            MONTH_LETTERS.forEach { Text(it, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)) }
        }
        months.map { it.month.year }.distinct().sortedDescending().forEach { year ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$year", style = MaterialTheme.typography.labelSmall.merge(NumberStyle), modifier = Modifier.width(37.dp))
                for (mon in 1..12) {
                    val r = byMonth[YearMonth.of(year, mon)]
                    val base = if ((r?.returnPct ?: 0.0) >= 0) v.gain else v.loss
                    val alpha = r?.let { (MIN_ALPHA + (1 - MIN_ALPHA) * abs(it.returnPct) / max).toFloat() } ?: 0f
                    Box(
                        Modifier.weight(1f).height(22.dp)
                            .background(if (r == null) Color.Transparent else base.copy(alpha = alpha), MaterialTheme.shapes.extraSmall)
                            .semantics { if (r != null) contentDescription = "${r.month.format(MON_YEAR)} ${pct(r.returnPct)}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (r != null) {
                            Text("%.0f".format(Locale.ROOT, r.returnPct).replace("-", IndianFormat.MINUS), maxLines = 1,
                                style = MaterialTheme.typography.labelSmall.merge(NumberStyle),
                                autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 11.sp))
                        }
                    }
                }
            }
        }
    }
}

private data class Cell(val text: String, val color: Color? = null)

@Composable
private fun Table(header: List<String>, rows: List<List<Cell>>) {
    val v = LocalVimanaColors.current
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            header.forEachIndexed { i, t ->
                Text(t.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1,
                    modifier = Modifier.weight(if (i == 0) FIRST_COL else 1f).padding(start = 4.dp),
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.labelSmall.fontSize))
            }
        }
        rows.forEach { r ->
            HorizontalDivider(color = v.cardBorder)
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {}) {
                r.forEachIndexed { i, c ->
                    val style = if (i == 0) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodySmall.merge(NumberStyle)
                    Text(c.text, style = style, color = c.color ?: Color.Unspecified,
                        textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1,
                        modifier = Modifier.weight(if (i == 0) FIRST_COL else 1f),
                        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.bodySmall.fontSize))
                }
            }
        }
        HorizontalDivider(color = v.cardBorder)
    }
}

private fun pct(x: Double): String = (if (x > 0) "+" else "") + "%.1f%%".format(Locale.ROOT, x).replace("-", IndianFormat.MINUS)
private fun rs(x: Double): String = "₹" + "%,.0f".format(Locale.forLanguageTag("en-IN"), x)

private val D: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val MON_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
private val MONTH_LETTERS = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
private const val MIN_ALPHA = 0.15
private const val PCT = 100.0
private const val FIRST_COL = 1.3f
