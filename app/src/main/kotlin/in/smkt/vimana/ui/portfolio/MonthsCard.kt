package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRow
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * "Month by month": booked result of each month since tracking started (the last six), with the pace needed for the
 * target month as a dashed line. Figures come from [LossRecovery.monthly]; nothing is worked out here.
 */
@Composable
internal fun MonthsCard(recovery: LossRecovery?, pace: Paise?, onOpenDays: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val months = recovery?.monthly.orEmpty().takeLast(MONTHS)
    val goal = pace?.takeIf { it.value > 0 }
    VimanaCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LabelValue(
                label = { Text("Month by month", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() }) },
                value = {
                    Text(goal?.let { "Pace line ${rs(it)}" }.orEmpty(), style = MaterialTheme.typography.labelMedium,
                        color = LocalVimanaColors.current.warning)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (months.isEmpty()) Note("Your booked result for each month appears here once a trade is closed.")
            else {
                Bars(months.map { it.second.value }, goal?.value)
                Row(Modifier.fillMaxWidth()) { months.forEach { (m, v) -> MonthLabel(m, v, Modifier.weight(1f)) } }
            }
        }
        HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
        LinkRow(Link(JournalPage.DAYS.title, "See which days made or lost money", onClick = onOpenDays))
    }
}

@Composable
private fun MonthLabel(m: YearMonth, v: Paise, modifier: Modifier) {
    val name = m.format(MONTH)
    val full = m.format(FULL) + ": " + IndianFormat.rupees(v, showPaise = false, signed = true)
    Column(modifier.clearAndSetSemantics { contentDescription = full }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(if (v.value == 0L) "0" else compact(v), style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = pnlColor(v), maxLines = 1)
    }
}

@Composable
private fun Bars(values: List<Long>, pace: Long?) {
    val v = LocalVimanaColors.current
    val axis = MaterialTheme.colorScheme.outline
    val top = maxOf(values.max(), pace ?: 0, 0)
    val bottom = minOf(values.min(), 0)
    val span = (top - bottom).coerceAtLeast(1).toFloat()
    Canvas(Modifier.fillMaxWidth().height(CHART_H)) {
        fun y(x: Long) = (top - x) / span * size.height
        val zero = y(0)
        val slot = size.width / values.size
        val w = minOf(slot * BAR_SHARE, BAR_MAX.toPx())
        values.forEachIndexed { i, x ->
            val x0 = slot * i + (slot - w) / 2
            val h = maxOf(kotlin.math.abs(y(x) - zero), MIN_BAR.toPx())
            val color = if (x > 0) v.gain else if (x < 0) v.loss else axis
            drawRoundRect(color, Offset(x0, if (x >= 0) zero - h else zero), Size(w, h), CornerRadius(BAR_ROUND.toPx()))
        }
        drawLine(axis, Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx())
        pace?.let {
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            drawLine(v.warning, Offset(0f, y(it)), Offset(size.width, y(it)), 1.5.dp.toPx(), pathEffect = dash)
        }
    }
}

private val MONTH = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
private val FULL = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private const val MONTHS = 6
private const val BAR_SHARE = 0.55f
private val BAR_MAX = 44.dp
private val BAR_ROUND = 3.dp
private val MIN_BAR = 2.dp
private val CHART_H = 110.dp
