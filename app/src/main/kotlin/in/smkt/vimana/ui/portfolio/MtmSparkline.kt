package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.ui.theme.NumberStyle
import `in`.smkt.vimana.ui.common.KpiTile
import `in`.smkt.vimana.ui.common.KpiGrid
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.LegView
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.common.MoneyRow
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.util.Locale
import `in`.smkt.vimana.core.portfolio.DailyMtm
import `in`.smkt.vimana.core.portfolio.MtmHistory
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset

/**
 * 30-day mark-to-market (desk layout): the running total of the recorded days as a line, green above ₹0 and red below,
 * with best and worst day, total and green/red days. Days without a snapshot are left out, never filled in.
 * Tap the chart to read a day.
 */
@Composable
internal fun MtmSparklineCard(rows: List<DailyMtm>) {
    val total = Paise(rows.sumOf { it.dayPnl.value })
    val trailing = rows.takeIf { it.isNotEmpty() }?.let { "30D " + IndianFormat.rupees(total, showPaise = false, signed = true) }
    SectionCard("30-day mark-to-market", trailing = trailing) {
        if (rows.isEmpty()) {
            Note("No daily snapshots yet. One is saved at each refresh on a trading day; days the app was not refreshed stay blank.")
            return@SectionCard
        }
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        Text("Your recorded days, ${rows.first().day.format(fmt)} to ${rows.last().day.format(fmt)} (${rows.size} ${if (rows.size == 1) "day" else "days"})",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val running = MtmHistory.running(rows)
        var pick by androidx.compose.runtime.remember(rows) { androidx.compose.runtime.mutableIntStateOf(rows.lastIndex) }
        val i = pick.coerceIn(rows.indices)
        val signed = { x: Paise -> IndianFormat.rupees(x, showPaise = false, signed = true) }
        // Words in the body font, only the amounts in mono; each amount stays on one line.
        val dayStyle = NumberStyle.toSpanStyle().copy(color = pnlColor(rows[i].dayPnl))
        val runStyle = NumberStyle.toSpanStyle().copy(color = pnlColor(running[i]))
        Text(buildAnnotatedString {
            append(rows[i].day.format(fmt) + " · day ")
            withStyle(dayStyle) { append(unbroken(signed(rows[i].dayPnl))) }
            append(" · running ")
            withStyle(runStyle) { append(unbroken(signed(running[i]))) }
        }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        RunningLine(running, i) { pick = it }
        val (sum, best, worst) = MtmHistory.stats(rows)
        val (green, red) = MtmHistory.greenRedDays(rows)
        KpiGrid(listOf(
            { m -> KpiTile("Best day", best?.let(signed), m, valueColor = best?.let { pnlColor(it) }) },
            { m -> KpiTile("Worst day", worst?.let(signed), m, valueColor = worst?.let { pnlColor(it) }) },
            { m -> KpiTile("Total", signed(sum), m, valueColor = pnlColor(sum)) },
            { m -> KpiTile("Green / red days", "$green / $red", m) },
        ))
        Note("Each day is that day's P&L (realised today + change in open positions) at the last refresh of the day. The line adds them up.")
    }
}

@Composable
private fun RunningLine(running: List<Paise>, pick: Int, onPick: (Int) -> Unit) {
    val gain = LocalVimanaColors.current.gain
    val loss = LocalVimanaColors.current.loss
    val axis = MaterialTheme.colorScheme.outline
    val marker = MaterialTheme.colorScheme.onSurface
    val last = running.last()
    Canvas(
        Modifier.fillMaxWidth().height(SPARK_HEIGHT.dp)
            .pointerInput(running) {
                detectTapGestures { o -> onPick(((o.x / size.width) * (running.size - 1) + HALF).toInt().coerceIn(running.indices)) }
            }
            .semantics {
                val end = IndianFormat.rupees(last, showPaise = false, signed = true)
                contentDescription = "Running total over ${running.size} recorded days, ending at $end"
            },
    ) {
        val hi = maxOf(running.maxOf { it.value }, 0L).toFloat()
        val lo = minOf(running.minOf { it.value }, 0L).toFloat()
        val span = (hi - lo).takeIf { it > 0f } ?: 1f
        val pad = 4.dp.toPx()
        fun y(v: Float) = pad + (size.height - 2 * pad) * (1 - (v - lo) / span)
        fun x(k: Int) = if (running.size == 1) size.width / 2 else size.width * k / (running.size - 1)
        drawLine(axis, Offset(0f, y(0f)), Offset(size.width, y(0f)), 1.dp.toPx(),
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        for (k in 1 until running.size) {
            val a = running[k - 1].value.toFloat(); val b = running[k].value.toFloat()
            drawLine(if ((a + b) / 2 >= 0) gain else loss, Offset(x(k - 1), y(a)), Offset(x(k), y(b)), 2.dp.toPx())
        }
        drawCircle(marker, radius = 3.5.dp.toPx(), center = Offset(x(pick), y(running[pick].value.toFloat())))
    }
}

/** Joins a leading sign to the rupee symbol so a line never breaks between "+" and "₹". */
private fun unbroken(amount: String) = amount.replaceFirst(SIGN, "$1\u2060")

private val SIGN = Regex("^([+\u2212-])")

private const val HALF = 0.5f

private const val SPARK_HEIGHT = 110
