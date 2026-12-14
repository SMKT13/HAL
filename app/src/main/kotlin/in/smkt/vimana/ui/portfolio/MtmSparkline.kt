package `in`.smkt.vimana.ui.portfolio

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
import androidx.compose.ui.geometry.Size

/** Daily P&L for the last 30 days: a bar per day with a snapshot, green above ₹0, red below. Tap a bar for its value. */
@Composable
internal fun MtmSparklineCard(rows: List<DailyMtm>) {
    SectionCard("Daily P&L, last 30 days") {
        if (rows.isEmpty()) {
            Note("No daily snapshots yet. One is saved at each refresh on a trading day; days the app was not refreshed stay blank.")
            return@SectionCard
        }
        var pick by androidx.compose.runtime.remember(rows) { androidx.compose.runtime.mutableIntStateOf(rows.lastIndex) }
        val sel = rows[pick.coerceIn(rows.indices)]
        Text("${sel.day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))}: " +
            IndianFormat.rupees(sel.dayPnl, showPaise = false, signed = true), color = pnlColor(sel.dayPnl), style = MaterialTheme.typography.bodyMedium)
        val gain = LocalVimanaColors.current.gain
        val loss = LocalVimanaColors.current.loss
        val axis = MaterialTheme.colorScheme.outline
        val (sum, best, worst) = MtmHistory.stats(rows)
        Canvas(
            Modifier.fillMaxWidth().height(SPARK_HEIGHT.dp)
                .pointerInput(rows) { detectTapGestures { o -> pick = (o.x / size.width * rows.size).toInt().coerceIn(rows.indices) } }
                .semantics { contentDescription = "Daily P&L for ${rows.size} days, total ${IndianFormat.rupees(sum, showPaise = false, signed = true)}" },
        ) {
            val hi = maxOf(rows.maxOf { it.dayPnl.value }, 0L).toFloat()
            val lo = minOf(rows.minOf { it.dayPnl.value }, 0L).toFloat()
            val span = (hi - lo).takeIf { it > 0f } ?: 1f
            fun y(v: Float) = size.height - (v - lo) / span * size.height
            val w = size.width / rows.size
            drawLine(axis, Offset(0f, y(0f)), Offset(size.width, y(0f)), 1f)
            rows.forEachIndexed { i, r ->
                val v = r.dayPnl.value.toFloat()
                val top = minOf(y(v), y(0f)); val bottom = maxOf(y(v), y(0f))
                drawRect(if (v >= 0) gain else loss, Offset(i * w + w * BAR_GAP, top),
                    Size(w * (1 - 2 * BAR_GAP), maxOf(bottom - top, 1f)), alpha = if (i == pick) 1f else DIM)
            }
        }
        ValueRow("Total of these days", IndianFormat.rupees(sum, showPaise = false, signed = true), pnlColor(sum))
        ValueRow("Best / worst day", "${best?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: "—"} / " +
            (worst?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: "—"))
        Note("Each bar is that day's P&L (realised today + change in open positions) at the last refresh of the day.")
    }
}

private const val SPARK_HEIGHT = 96
private const val BAR_GAP = 0.15f
private const val DIM = 0.6f
