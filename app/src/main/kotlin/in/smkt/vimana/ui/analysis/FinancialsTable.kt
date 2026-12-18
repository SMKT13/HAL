package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.core.fundamentals.FinMetric
import `in`.smkt.vimana.core.fundamentals.FinPeriod
import `in`.smkt.vimana.core.fundamentals.Financials
import `in`.smkt.vimana.core.fundamentals.FundamentalValue
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Desk-style financials table: metrics as rows, the latest periods as columns, tap a row to chart it.
 * Display only; values come from [Financials.series] exactly as the chart uses them.
 */
@Composable
internal fun FinTable(rows: List<FundamentalValue>, period: FinPeriod, picked: FinMetric, onPick: (FinMetric) -> Unit) {
    val series = FinMetric.entries.associateWith { Financials.series(rows, it, period) }
    val all = series.values.flatten().map { it.period }.distinct().sorted()
    if (all.isEmpty()) return
    val v = LocalVimanaColors.current
    // Four periods on a normal phone, three on the narrowest, so figures never run into each other.
    BoxWithConstraints {
        val periods = all.takeLast(if (maxWidth < NARROW) FIN_COLUMNS - 1 else FIN_COLUMNS)
        Column {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text("₹ CR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(FIN_LABEL_WIDTH.dp))
                periods.forEach {
                    Text(MONTH.format(it).uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(1f).padding(start = CELL_GAP))
                }
            }
            FinMetric.entries.forEach { m ->
                HorizontalDivider(color = v.cardBorder)
                val on = m == picked
                val byPeriod = series.getValue(m).associate { it.period to it.value }
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (on) v.info.copy(alpha = HIGHLIGHT) else MaterialTheme.colorScheme.surface.copy(alpha = 0f))
                        .clickable(role = Role.Button, onClickLabel = "Chart ${m.label}") { onPick(m) }
                        .semantics { selected = on }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(m.label, style = MaterialTheme.typography.bodySmall, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.width(FIN_LABEL_WIDTH.dp))
                    periods.forEach { p ->
                        Text(byPeriod[p]?.let { tableFormat(m, it) } ?: "—", style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                            textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(1f).padding(start = CELL_GAP),
                            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.bodySmall.fontSize))
                    }
                }
            }
            HorizontalDivider(color = v.cardBorder)
        }
    }
}

/** Table cells: crore figures without the unit (the header says ₹ cr), margin in %, EPS in rupees. */
private fun tableFormat(m: FinMetric, x: Double) = when (m.unit) {
    "%" -> "%.1f%%".format(Locale.ROOT, x).replace("-", IndianFormat.MINUS)
    "₹" -> "%.2f".format(Locale.ROOT, x).replace("-", IndianFormat.MINUS)
    else -> IndianFormat.group(x.roundToLong())
}

private const val FIN_COLUMNS = 4
private const val FIN_LABEL_WIDTH = 88
private val NARROW = 340.dp
private val CELL_GAP = 6.dp
