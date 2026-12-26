package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.core.analysis.LevelFit
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.portfolio.trendColor
import `in`.smkt.vimana.ui.portfolio.trendTag
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle

/** The chart with what the trend rule says, your own levels drawn across it, and the range picker under it. */
@Composable
internal fun ChartCard(a: AnalysisState, ui: MarketPageUi, onRange: (ChartRange) -> Unit, onStyle: (ChartStyle) -> Unit, onRefresh: () -> Unit) {
    var scrub by remember(a.range, a.chart.candles.size) { mutableStateOf<Int?>(null) }
    var averages by rememberSaveable { mutableStateOf(true) }
    var mine by rememberSaveable { mutableStateOf(true) }
    val levels = if (mine) ui.levels else emptyList()
    VimanaCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChartHeader(ui.trend, ui.refreshing, onRefresh)
            Readout(a, scrub)
            if (a.chart.isEmpty) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Note("No ${a.range.label} price history stored yet.")
                }
            } else {
                PriceChart(a.chart, ui.style, chartWords(a, levels), showAverages = averages, scrubIndex = scrub, onScrub = { scrub = it }, levels = levels)
                levelsOffChart(LevelFit.of(a.chart.priceMin, a.chart.priceMax, levels) { it.price })?.let { Note(it) }
                if (averages) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Legend("20-day", Ema20Color); Legend("50-day", Ema50Color); Legend("200-day", Sma200Color)
                }
            }
            PillTabs(ChartRange.entries, a.range, { it.label }, onRange)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val candles = ui.style == ChartStyle.CANDLE
                SmallToggle("Candles", candles) { onStyle(if (candles) ChartStyle.LINE else ChartStyle.CANDLE) }
                SmallToggle("Averages", averages) { averages = !averages }
                if (ui.levels.isNotEmpty()) SmallToggle("Your levels", mine) { mine = !mine }
            }
        }
    }
}

@Composable
private fun ChartHeader(trend: TrendSignal?, refreshing: Boolean, onRefresh: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(trend?.let { "Trend rule: " + trendTag(it).lowercase() } ?: "HAL price", style = MaterialTheme.typography.titleMedium,
            color = trend?.let { trendColor(it) } ?: MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f).semantics { heading() })
        CardAction(onClick = onRefresh, enabled = !refreshing) { Text(if (refreshing) "Refreshing…" else "Refresh") }
    }
    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
}

/** The chart in words, for TalkBack. */
private fun chartWords(a: AnalysisState, levels: List<ChartLevel>): String {
    val bars = a.chart.candles
    return "HAL ${a.range.label} chart, ${bars.size} bars. Last ${f2(bars.last().close)}, " +
        "high ${f2(bars.maxOf { it.high })}, low ${f2(bars.minOf { it.low })}." +
        if (levels.isEmpty()) "" else " Your levels: " + levels.joinToString(", ") { levelText(it) } + "."
}

/** The touched bar's open, high, low and close; otherwise the change over the whole range. */
@Composable
private fun Readout(a: AnalysisState, scrub: Int?) {
    val candles = a.chart.candles
    if (candles.isEmpty()) return
    val bar = scrub?.let { candles.getOrNull(it) }
    val first = candles.first().close
    val mono = MaterialTheme.typography.labelMedium.merge(NumberStyle)
    if (bar != null) {
        val change = bar.close - first
        Text((if (a.range.interval == "1d") DAY else DAY_TIME).format(bar.time) +
            "  O ${f2(bar.open)}  H ${f2(bar.high)}  L ${f2(bar.low)}  C ${f2(bar.close)}", style = mono)
        Text("${signed(change)} (${IndianFormat.percent(change / first * 100)}) vs start of ${a.range.label}",
            style = mono, color = signColor(change))
    } else {
        val change = candles.last().close - first
        Text("${a.range.label}  ${signed(change)} (${IndianFormat.percent(change / first * 100)})", style = mono, color = signColor(change))
    }
    Text(listOfNotNull(a.chartSource?.source, "touch the chart to read a bar".takeIf { bar == null }).joinToString(" · "),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SmallToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelMedium,
        color = if (selected) LocalVimanaColors.current.info else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, if (selected) LocalVimanaColors.current.info else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .toggleable(value = selected, role = Role.Switch, onValueChange = { onClick() })
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
