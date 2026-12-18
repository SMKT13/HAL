package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.ui.common.RollingText
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.core.market.MarketClock
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.upstox.LiveFeed
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

/** Big price, day change, interactive chart and range selector: the first thing on screen. */
@Composable
internal fun Hero(
    a: AnalysisState, style: ChartStyle,
    live: LiveFeed.Status, connected: Boolean, feedMarketStatus: String?,
    onRange: (ChartRange) -> Unit, onStyle: (ChartStyle) -> Unit,
    myPnl: Paise? = null,
) {
    val colors = LocalVimanaColors.current
    val spot = a.quotes[MarketKeys.SPOT]
    var scrub by remember(a.range, a.chart.candles.size) { mutableStateOf<Int?>(null) }
    var averages by rememberSaveable { mutableStateOf(true) }
    val candles = a.chart.candles
    val scrubbed = scrub?.let { candles.getOrNull(it) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Hindustan Aeronautics", style = MaterialTheme.typography.titleMedium)
                Text("HAL · NSE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val session = feedMarketStatus?.let { MarketClock.fromFeed(it) }
                ?: MarketClock.session(ZonedDateTime.now(IST)).label
            val open = session.startsWith("Open", ignoreCase = true)
            Pill(
                (if (connected && live.state == LiveFeed.State.LIVE) "● Live · " else "") + session,
                if (open) colors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                if (open) colors.gainSoft else MaterialTheme.colorScheme.surfaceContainerHigh,
                Modifier.semantics { contentDescription = "Market " + session + if (feedMarketStatus == null) ", estimated from clock, holidays not known" else "" },
            )
        }

        // Price line: the scrubbed bar while touching, otherwise the latest spot quote.
        val priceText: String?
        val changeText: String?
        val changeValue: Double?
        val caption: String
        if (scrubbed != null) {
            val first = candles.first().close
            priceText = "₹" + "%,.2f".format(scrubbed.close)
            changeValue = scrubbed.close - first
            changeText = signed(changeValue) + " (" + IndianFormat.percent(changeValue / first * 100) + ")"
            caption = (if (a.range.interval == "1d") DAY else DAY_TIME).format(scrubbed.time) + " · vs start of ${a.range.label}"
        } else if (spot != null) {
            val last = spot.lastPaise / 100.0
            val prev = spot.previousClosePaise?.let { it / 100.0 }
            priceText = "₹" + IndianFormat.price(Paise(spot.lastPaise))
            changeValue = prev?.let { last - it }
            changeText = if (prev != null && prev != 0.0) signed(last - prev) + " (" + IndianFormat.percent((last - prev) / prev * 100) + ")" else null
            val stale = Duration.between(Instant.ofEpochMilli(spot.asOfMillis), Instant.now()) > Duration.ofMinutes(20)
            caption = (if (changeText != null) "Today · " else "") + stamp(spot.source, spot.asOfMillis) + if (stale) " · stale" else ""
        } else {
            priceText = null; changeText = null; changeValue = null; caption = "No price yet. Tap Refresh below."
        }
        RollingText(spot?.lastPaise, priceText ?: "Price unavailable",
            style = if (priceText != null) MaterialTheme.typography.displaySmall.merge(NumberStyle) else MaterialTheme.typography.headlineSmall,
            color = if (priceText != null) MaterialTheme.colorScheme.onSurface else colors.stale)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            changeText?.let { Text(it, style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = signColor(changeValue)) }
            Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MyPnlChip(myPnl)

        Spacer(Modifier.height(4.dp))
        if (a.chart.isEmpty) {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                Note("No ${a.range.label} price history stored yet.")
            }
        } else {
            PriceChart(
                a.chart, style,
                "HAL ${a.range.label} chart, ${candles.size} bars. Last ${f2(candles.last().close)}, high ${f2(candles.maxOf { it.high })}, low ${f2(candles.minOf { it.low })}.",
                showAverages = averages, scrubIndex = scrub, onScrub = { scrub = it },
            )
        }
        RangeTabs(a.range, onRange)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallToggle(if (style == ChartStyle.LINE) "Show candles" else "Show line", selected = false) {
                onStyle(if (style == ChartStyle.LINE) ChartStyle.CANDLE else ChartStyle.LINE)
            }
            SmallToggle("Averages", selected = averages) { averages = !averages }
            Spacer(Modifier.weight(1f))
            a.chartSource?.let { Text(it.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (averages && !a.chart.isEmpty) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Legend("EMA 20", Ema20Color); Legend("EMA 50", Ema50Color); Legend("SMA 200", Sma200Color)
            }
        }
    }
}

private const val PAISE_PER_RUPEE = 100.0
private fun signed(x: Double) = IndianFormat.rupees(
    Paise(kotlin.math.round(x * PAISE_PER_RUPEE).toLong()), signed = true,
)

@Composable
private fun RangeTabs(selected: ChartRange, onRange: (ChartRange) -> Unit) {
    PillTabs(ChartRange.entries, selected, { it.label }, onRange, Modifier.padding(top = 4.dp))
}

@Composable
private fun SmallToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelMedium,
        color = if (selected) LocalVimanaColors.current.info else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, if (selected) LocalVimanaColors.current.info else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** "Your P&L today" from the accounting engine; nothing when there are no positions or it is unknown. */
@Composable
private fun MyPnlChip(p: Paise?) {
    if (p == null) return
    val colors = LocalVimanaColors.current
    Pill("Your P&L today " + IndianFormat.rupees(p, showPaise = false, signed = true),
        if (p.value >= 0) colors.gain else colors.loss, if (p.value >= 0) colors.gainSoft else colors.lossSoft)
}
