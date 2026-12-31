package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.journal.ResultGroup
import `in`.smkt.vimana.core.journal.ResultStory
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRow
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Where the rows of [PastCard] lead. */
internal class PastNav(val onYears: () -> Unit, val onTrades: () -> Unit)

/** The line through Your HAL story: the booked result from the first trade, and a dot for today ([now] counts open positions too). */
@Composable
internal fun StoryLineCard(s: ResultStory, now: Paise?, today: LocalDate) {
    val colors = LocalVimanaColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val label = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val first = s.points.first().date
    val end = maxOf(today, s.points.last().date)
    val dot = now ?: s.points.last().total
    val words = "Your booked result from ${first.format(DAY_YEAR)}, now ${signed(s.points.last().total)}." +
        (s.lowest?.let { " Lowest ${signed(it.total)} on ${it.date.format(DAY_YEAR)}." } ?: "") +
        (now?.let { " With open positions ${signed(it)}." } ?: "")
    VimanaCard {
        Column(Modifier.padding(16.dp).semantics(mergeDescendants = true) { contentDescription = words }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT.dp)) {
                val totals = s.points.map { it.total.value } + dot.value + 0L
                val hi = totals.max().toFloat()
                val span = (hi - totals.min()).takeIf { it > 0f } ?: 1f
                val days = (end.toEpochDay() - first.toEpochDay()).coerceAtLeast(1)
                // Room for the words above the zero line, for the lowest point's label below, and for half the dot at the right edge.
                val top = LABEL_ROOM.dp.toPx()
                val right = size.width - DOT.dp.toPx()
                fun x(d: LocalDate) = right * (d.toEpochDay() - first.toEpochDay()) / days
                fun y(v: Long) = top + (size.height - 2 * top) * (hi - v) / span

                val zero = y(0)
                drawLine(colors.gain, Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                val zeroText = measurer.measure("Zero", label)
                drawText(zeroText, colors.gain, Offset(size.width - zeroText.size.width, zero - zeroText.size.height))

                val line = Path().apply {
                    moveTo(0f, zero)
                    var last = zero
                    s.points.forEach { p -> lineTo(x(p.date), last); last = y(p.total.value); lineTo(x(p.date), last) }
                    lineTo(right, last)
                }
                drawPath(line, ink, style = Stroke(STROKE.dp.toPx()))

                s.lowest?.let { low ->
                    val at = Offset(x(low.date), y(low.total.value))
                    drawCircle(colors.loss, DOT.dp.toPx() - 1.dp.toPx(), at)
                    val t = measurer.measure("Lowest ${rupees(low.total)}", label)
                    drawText(t, ink, Offset((at.x - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), at.y + DOT.dp.toPx()))
                }
                drawCircle(colors.warning, DOT.dp.toPx(), Offset(right, y(dot.value)))
            }
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(first.format(MONTH), style = label, color = muted)
                Text(if (now == null) "Today" else "Today, with open positions", style = label, color = colors.warning)
            }
        }
    }
}

/** What was won back since the lowest point, then what worked, what hurt and what the puts came to. */
@Composable
private fun PastCard(s: ResultStory, nav: PastNav) {
    val colors = LocalVimanaColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val head = pastHead(s)
    VimanaCard {
        Column(Modifier.padding(16.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(head.title, style = MaterialTheme.typography.labelMedium, color = muted)
            Text(signed(head.amount), style = MaterialTheme.typography.headlineLarge.merge(NumberStyle), fontWeight = FontWeight.Bold,
                color = pnlColor(head.amount))
            Text(head.detail, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        pastRows(s).forEach { r ->
            HorizontalDivider(color = colors.cardBorder)
            LinkRow(Link(r.title, r.detail, signed(r.amount), pnlColor(r.amount), onClick = if (r.puts) nav.onTrades else nav.onYears))
        }
        HorizontalDivider(color = colors.cardBorder)
        Text(pastNote(s), style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(16.dp))
    }
}

/** The Past view: [PastCard], or a line saying nothing is booked yet. */
@Composable
internal fun PastView(s: ResultStory?, nav: PastNav) {
    if (s != null) return PastCard(s, nav)
    VimanaCard {
        Text("Nothing booked yet. Once you close a trade or import your history, your result over time shows here.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
    }
}

internal data class PastHead(val title: String, val amount: Paise, val detail: String)

internal fun pastHead(s: ResultStory): PastHead {
    val low = s.lowest
    val won = s.wonBack
    return when {
        low == null || won == null -> PastHead("Booked so far", s.points.last().total, "Your booked result has never been below zero.")
        won.value == 0L -> PastHead("Your lowest point so far", low.total, "Reached on ${low.date.format(DAY_YEAR)}.")
        else -> PastHead("Won back since ${low.date.format(DAY_YEAR)}", won, "That is ${s.wonBackPercent}% of the ${rupees(-low.total)} you were down.")
    }
}

internal data class PastRow(val title: String, val detail: String, val amount: Paise, val puts: Boolean = false)

internal fun pastRows(s: ResultStory): List<PastRow> = listOfNotNull(
    s.best?.let { PastRow("What worked", words(it), it.net) },
    s.worst?.let { PastRow("What hurt", words(it), it.net) },
    s.puts?.let { PastRow(if (it.net.value > 0) "What your puts made" else "What your puts cost", words(it), it.net, puts = true) },
)

internal fun pastNote(s: ResultStory): String = "Booked results after charges. Years run from April to March." +
    (s.enteredAsOne?.let { " ${signed(it.total)} from your lifetime loss entry, not from single trades, counts on ${it.date.format(DAY_YEAR)}." } ?: "")

private fun words(g: ResultGroup): String {
    val kind = when (g.type) {
        InstrumentType.FUTURE -> "Futures"
        InstrumentType.CALL -> "Calls"
        InstrumentType.PUT -> "Puts"
        InstrumentType.EQUITY -> "Shares"
    }
    val trades = if (g.trades == 1) "1 trade" else "${g.trades} trades"
    return g.year?.let { "$kind in ${it.label}, $trades" } ?: "$trades, all years"
}

private fun rupees(p: Paise) = IndianFormat.rupees(p, showPaise = false)
private fun signed(p: Paise) = IndianFormat.rupees(p, showPaise = false, signed = true)
private val DAY_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
private const val CHART_HEIGHT = 180
private const val LABEL_ROOM = 20
private const val DOT = 5
private const val STROKE = 2
