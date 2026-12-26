package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.HedgeGap
import `in`.smkt.vimana.core.risk.PriceLadder
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.MISSING
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.missing
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.portfolio.floorText
import `in`.smkt.vimana.ui.portfolio.ladderOf
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The open position in one card: result, where HAL is between your worst and best prices, and how far the loss can go. */
@Composable
internal fun PositionGlance(p: PortfolioState, trend: TrendSignal?, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val s = p.summary
    VimanaCard(onClick = onOpen) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.valuations.isEmpty()) {
                Text("No open position", style = MaterialTheme.typography.titleSmall)
                Text("Add a trade in Position to see what it can make or lose.", style = MaterialTheme.typography.bodySmall, color = muted)
                return@Column
            }
            Result(p)
            val ladder = remember(p.payoff, p.spotPrice, p.underlyingPrice, p.recovery, trend) { ladderOf(p, trend) } ?: return@Column
            PriceBar(ladder)
            Text(limitText(ladder, p.hedge?.gap), style = MaterialTheme.typography.labelMedium, color = muted)
        }
    }
}

@Composable
private fun Result(p: PortfolioState) {
    val s = p.summary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // With a missing price the total is unknown: show the priced positions only, and say so.
    val shown = s.openPnl ?: s.pricedOpenPnl.takeIf { s.pricedCount > 0 }
    LabelValue(
        label = {
            Column {
                Text(if (s.openPnl == null) "Open position, ${partText(s)}" else "Your open position", style = MaterialTheme.typography.labelMedium,
                    color = if (s.openPnl == null) LocalVimanaColors.current.stale else muted)
                Text(shown?.let(::signed) ?: MISSING, style = MaterialTheme.typography.titleLarge.merge(NumberStyle), fontWeight = FontWeight.SemiBold,
                    color = if (shown == null) muted else pnlColor(shown), modifier = Modifier.missing(shown == null))
            }
        },
        value = {
            Text(
                buildAnnotatedString {
                    s.todayPnl?.let { t ->
                        withStyle(NumberStyle.toSpanStyle().copy(color = pnlColor(t))) { append(signed(t)) }
                        append(" " + MarketCalendar.dayWord(p.pnlDay ?: p.today, p.today))
                    }
                },
                style = MaterialTheme.typography.labelMedium, color = muted,
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun partText(s: PortfolioSummary) =
    if (s.pricedCount == 0) "no prices yet" else "${s.pricedCount} of ${s.valuations.size} priced"

private fun signed(x: Paise) = IndianFormat.rupees(x, showPaise = false, signed = true)

private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "Your loss stops at ₹2,16,015 until 25 Jan.", or the ladder's own words when nothing stops it. Never states a cap that is not there. */
internal fun limitText(l: PriceLadder, gap: HedgeGap?): AnnotatedString = buildAnnotatedString {
    val worst = l.rungs.firstOrNull { PriceLadder.Mark.Worst in it.marks }?.pnl
    if (l.floor != PriceLadder.Floor.STOPS_BELOW || worst == null || worst.value >= 0) {
        append(floorText(l, gap))
        return@buildAnnotatedString
    }
    append("Your loss stops at ")
    withStyle(NumberStyle.toSpanStyle().copy(fontWeight = FontWeight.SemiBold)) { append(IndianFormat.rupees(Paise(-worst.value), showPaise = false)) }
    append((gap?.let { " until ${it.hedgeEnds.format(DAY)}" } ?: "") + ", at expiry.")
}

/** One label on the bar: how far along it sits (0 to 1) and which to keep first when two would touch. */
private class BarMark(val at: Float, val text: String, val color: Color, val strong: Boolean = false)

/** The price ladder laid flat: red where the position loses, green where it gains, with HAL now as the dot. */
@Composable
private fun PriceBar(l: PriceLadder) {
    val v = LocalVimanaColors.current
    val text = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val low = l.rungs.last().price.value
    val span = (l.rungs.first().price.value - low).coerceAtLeast(1)
    fun at(r: PriceLadder.Rung) = (r.price.value - low).toFloat() / span
    fun marks(m: PriceLadder.Mark, name: String, color: Color, strong: Boolean = false) = l.rungs.filter { m in it.marks }
        .map { BarMark(at(it), "$name " + IndianFormat.group(Math.round(it.price.rupees)), color, strong) }
    val now = marks(PriceLadder.Mark.Now, "HAL", text, strong = true)
    val warning = marks(PriceLadder.Mark.Warning, "Warning", v.warning)
    val worst = marks(PriceLadder.Mark.Worst, if (l.floor == PriceLadder.Floor.STOPS_BELOW) "Floor" else "Worst", muted)
    val gains = marks(PriceLadder.Mark.BreakEven, "Even", muted) + marks(PriceLadder.Mark.Recovered, "All back", muted)
    val ticks = worst + warning + gains.map { BarMark(it.at, it.text, v.gain) }
    Column(Modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MarkRow(now + warning)
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val h = 4.dp.toPx()
            l.rungs.zipWithNext { high, lower ->
                val color = if (high.pnl.value >= 0 && lower.pnl.value >= 0) v.gain else v.loss
                val x = at(lower) * size.width
                drawRect(color.copy(alpha = BAR_ALPHA), Offset(x, (size.height - h) / 2), Size(at(high) * size.width - x, h))
            }
            fun x(m: BarMark, room: Float) = (m.at * size.width).coerceIn(room, size.width - room)
            ticks.forEach { t -> x(t, 1.dp.toPx()).let { drawLine(t.color, Offset(it, 0f), Offset(it, size.height), 2.dp.toPx()) } }
            now.forEach { drawCircle(text, 6.dp.toPx(), Offset(x(it, 6.dp.toPx()), size.height / 2)) }
        }
        MarkRow(worst + gains)
    }
}

/** Labels centred on their marks and kept inside the bar. One that would touch an earlier one is left out; the ladder on Position has them all. */
@Composable
private fun MarkRow(marks: List<BarMark>) {
    if (marks.isEmpty()) return
    Layout(
        content = {
            marks.forEach { m ->
                Text(m.text, style = MaterialTheme.typography.labelSmall, color = m.color, maxLines = 1,
                    fontWeight = if (m.strong) FontWeight.SemiBold else FontWeight.Medium)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { items, c ->
        val gap = 8.dp.roundToPx()
        val placed = mutableListOf<IntRange>()
        val spots = items.map { it.measure(Constraints(maxWidth = c.maxWidth)) }.mapIndexedNotNull { i, t ->
            val x = (marks[i].at * c.maxWidth - t.width / 2f).toInt().coerceIn(0, maxOf(0, c.maxWidth - t.width))
            val taken = x - gap..x + t.width + gap
            if (placed.any { it.first < x + t.width && x < it.last }) null else { placed += taken; t to x }
        }
        layout(c.maxWidth, spots.maxOf { it.first.height }) { spots.forEach { (t, x) -> t.place(x, 0) } }
    }
}

private const val BAR_ALPHA = 0.55f
