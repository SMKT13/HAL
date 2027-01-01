package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.journal.ResultStory
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private class LineColors(val past: Color, val low: Color, val zero: Color, val today: Color, val ahead: Color, val muted: Color)

/** What [StoryLineCard] is about on the page it is on. */
internal enum class StoryView { PAST, AHEAD }

/**
 * Your result as one line, on Journal and on What if HAL moves: the booked result from the first trade, a dot for today ([now] counts open positions too) and
 * the range [ahead] of it. The part that [view] is about is drawn strong, the rest faint.
 */
@Composable
internal fun StoryLineCard(s: ResultStory, now: Paise?, today: LocalDate, ahead: List<ResultRange>, view: StoryView) {
    val colors = LocalVimanaColors.current
    val scheme = MaterialTheme.colorScheme
    fun Color.on(v: StoryView) = if (view == v) this else copy(alpha = alpha * FAINT)
    val inks = LineColors(scheme.onSurface.on(StoryView.PAST), colors.loss.on(StoryView.PAST), colors.gain, colors.warning,
        scheme.tertiary.on(StoryView.AHEAD), scheme.onSurfaceVariant)
    val label = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val words = lineWords(s, now, ahead)
    VimanaCard {
        Canvas(Modifier.padding(16.dp).fillMaxWidth().height(CHART_HEIGHT.dp).semantics { contentDescription = words }) {
            StoryDrawing(this, s, now ?: s.points.last().total, maxOf(today, s.points.last().date), ahead, inks, measurer, label).draw()
        }
    }
}

internal fun lineWords(s: ResultStory, now: Paise?, ahead: List<ResultRange>): String = listOfNotNull(
    "Your booked result from ${s.points.first().date.format(DAY_YEAR)}, now ${signed(s.points.last().total)}.",
    s.lowest?.let { "Lowest ${signed(it.total)} on ${it.date.format(DAY_YEAR)}." },
    now?.let { "With open positions ${signed(it)}." },
    ahead.lastOrNull()?.let { "By ${it.date.format(DAY_YEAR)} between ${signed(it.low)} and ${signed(it.high)} in the middle 8 of 10 past outcomes." },
).joinToString(" ")

@Suppress("LongParameterList")
private class StoryDrawing(
    private val scope: DrawScope, private val s: ResultStory, private val dot: Paise, private val end: LocalDate,
    private val ahead: List<ResultRange>, private val inks: LineColors, private val measurer: TextMeasurer, private val label: TextStyle,
) {
    private fun px(dp: Int) = with(scope) { dp.dp.toPx() }
    private val width = scope.size.width
    private val first = s.points.first().date

    /** Where today stands: the right edge, less half the dot, or further left when there is a range to draw after it. */
    private val todayX = if (ahead.isEmpty()) width - px(DOT) else width * PAST_SHARE
    private val values = s.points.map { it.total.value } + ahead.flatMap { listOf(it.low.value, it.high.value) } + dot.value + 0L
    private val hi = values.max().toFloat()
    private val span = (hi - values.min()).takeIf { it > 0f } ?: 1f

    private fun x(d: LocalDate) = todayX * (d.toEpochDay() - first.toEpochDay()) / (end.toEpochDay() - first.toEpochDay()).coerceAtLeast(1)
    private fun aheadX(d: LocalDate): Float {
        val days = (ahead.last().date.toEpochDay() - end.toEpochDay()).coerceAtLeast(1)
        return todayX + (width - todayX) * (d.toEpochDay() - end.toEpochDay()) / days
    }

    /** Leaves room for words above the top value, and below the lowest for its label and the dates. */
    private fun y(v: Long) = px(LABEL_ROOM) + (scope.size.height - px(LABEL_ROOM) * LABEL_ROWS) * (hi - v) / span

    fun draw() {
        zeroLine()
        if (ahead.isNotEmpty()) range()
        booked()
        lowest()
        scope.drawCircle(inks.today, px(DOT), Offset(todayX, y(dot.value)))
        dates()
    }

    private fun zeroLine() {
        val dash = PathEffect.dashPathEffect(floatArrayOf(px(4), px(4)))
        scope.drawLine(inks.zero, Offset(0f, y(0)), Offset(width, y(0)), px(1), pathEffect = dash)
        // Just after today, where the booked line can't run through it.
        text("Zero", inks.zero, todayX + px(DOT), y(0) - px(LABEL_ROOM) * ABOVE, START)
    }

    private fun range() {
        val from = Offset(todayX, y(dot.value))
        val area = Path().apply {
            moveTo(from.x, from.y)
            ahead.forEach { lineTo(aheadX(it.date), y(it.high.value)) }
            ahead.reversed().forEach { lineTo(aheadX(it.date), y(it.low.value)) }
            close()
        }
        scope.drawPath(area, inks.ahead.copy(alpha = inks.ahead.alpha * AREA))
        val middle = Path().apply { moveTo(from.x, from.y); ahead.forEach { lineTo(aheadX(it.date), y(it.mid.value)) } }
        scope.drawPath(middle, inks.ahead, style = Stroke(px(STROKE)))
    }

    private fun booked() {
        val line = Path().apply {
            moveTo(0f, y(0))
            var last = y(0)
            s.points.forEach { p -> lineTo(x(p.date), last); last = y(p.total.value); lineTo(x(p.date), last) }
            lineTo(todayX, last)
        }
        scope.drawPath(line, inks.past, style = Stroke(px(STROKE)))
    }

    private fun lowest() {
        val low = s.lowest ?: return
        val at = Offset(x(low.date), y(low.total.value))
        scope.drawCircle(inks.low, px(DOT - 1), at)
        text("Lowest ${rupees(low.total)}", inks.past, at.x, at.y + px(DOT), MIDDLE)
    }

    private fun dates() {
        val y = scope.size.height - px(LABEL_ROOM) * ABOVE
        text(first.format(MONTH), inks.muted, 0f, y, START)
        text("Today", inks.today, todayX, y, if (ahead.isEmpty()) END else MIDDLE)
        if (ahead.isNotEmpty()) text(ahead.last().date.format(DAY), inks.muted, width, y, END)
    }

    /** Words at [x], lying after it, around it or before it as [anchor] says, kept inside the card. */
    private fun text(words: String, color: Color, x: Float, y: Float, anchor: Float) {
        val t = measurer.measure(words, label)
        scope.drawText(t, color, Offset((x - t.size.width * anchor).coerceIn(0f, (width - t.size.width).coerceAtLeast(0f)), y))
    }
}

private fun rupees(p: Paise) = IndianFormat.rupees(p, showPaise = false)
private fun signed(p: Paise) = IndianFormat.rupees(p, showPaise = false, signed = true)
private val DAY_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
private const val CHART_HEIGHT = 200
private const val LABEL_ROOM = 20
private const val LABEL_ROWS = 3
private const val ABOVE = 0.85f
private const val DOT = 5
private const val STROKE = 2
private const val PAST_SHARE = 0.6f
private const val FAINT = 0.4f
private const val AREA = 0.3f
private const val START = 0f
private const val MIDDLE = 0.5f
private const val END = 1f
