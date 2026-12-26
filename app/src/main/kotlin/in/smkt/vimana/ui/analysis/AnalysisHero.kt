package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.data.db.QuoteEntity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import `in`.smkt.vimana.core.analysis.RangePosition
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.VimanaCard
import kotlin.math.roundToInt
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
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Desk-style price card: name and session, big price and day change, today's range and the 52-week range, then
 * previous close, open and the day's high and low. Values the app doesn't have stay "Unavailable".
 */
@Composable
internal fun PriceHero(
    a: AnalysisState, live: LiveFeed.Status, connected: Boolean, feedMarketStatus: String?, myPnl: MyPnl? = null,
    holidays: Map<LocalDate, String>? = null,
) {
    val colors = LocalVimanaColors.current
    val spot = a.quotes[MarketKeys.SPOT]
    VimanaCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("NSE: HAL · EQ", style = MaterialTheme.typography.labelSmall.merge(NumberStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                val session = feedMarketStatus?.let { MarketClock.fromFeed(it) }
                    ?: MarketClock.session(ZonedDateTime.now(IST), holidays).label
                val open = session.startsWith("Open", ignoreCase = true)
                val byClock = if (feedMarketStatus != null) "" else ", by the clock" + if (holidays == null) ", holidays not known" else ""
                Pill(
                    (if (connected && live.state == LiveFeed.State.LIVE) "● Live · " else "") + session,
                    if (open) colors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                    if (open) colors.gainSoft else MaterialTheme.colorScheme.surfaceContainerHigh,
                    Modifier.semantics { contentDescription = "Market $session$byClock" },
                )
            }
            Text("Hindustan Aeronautics", style = MaterialTheme.typography.titleLarge)
            PriceLines(spot, holidays)
            MyPnlChip(myPnl)

            Spacer(Modifier.height(4.dp))
            SessionStats(a, spot)
        }
    }
}

/** Big price, the day's change with an arrow, and where and when the price came from. */
@Composable
private fun PriceLines(spot: QuoteEntity?, holidays: Map<LocalDate, String>?) {
    val colors = LocalVimanaColors.current
    val priceText = spot?.let { "₹" + IndianFormat.price(Paise(it.lastPaise)) }
    RollingText(spot?.lastPaise, priceText ?: "Price unavailable",
        style = if (priceText != null) MaterialTheme.typography.displaySmall.merge(NumberStyle) else MaterialTheme.typography.headlineSmall,
        color = if (priceText != null) MaterialTheme.colorScheme.onSurface else colors.stale)
    if (spot == null) { Note("No price yet. Tap Refresh in Overview."); return }
    val last = spot.lastPaise / PAISE_PER_RUPEE
    val prev = spot.previousClosePaise?.takeIf { it != 0L }?.let { it / PAISE_PER_RUPEE }
    prev?.let {
        val change = last - it
        val arrow = when { change > 0 -> "▲ "; change < 0 -> "▼ "; else -> "" }
        Text(arrow + signed(change) + " (" + IndianFormat.percent(change / it * 100) + ")",
            style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = signColor(change))
    }
    val stale = Duration.between(Instant.ofEpochMilli(spot.asOfMillis), Instant.now()) > Duration.ofMinutes(STALE_MINUTES)
    val day = if (prev != null) moveDay(spot.asOfMillis, LocalDate.now(IST), holidays) else ""
    Text(day + stamp(spot.source, spot.asOfMillis) + if (stale) " · stale" else "",
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Day and 52-week range bars, then previous close, open, day high and day low. */
@Composable
private fun SessionStats(a: AnalysisState, spot: QuoteEntity?) {
    RangeBar("Day range", a.ranges?.day, "No bars from today's session yet.")
    RangeBar("52-week range", a.ranges?.week52, "Needs a year of daily prices.")
    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = LocalVimanaColors.current.cardBorder)
    val day = a.ranges?.day
    StatGrid(listOf(
        { m -> StatTile("Previous close", spot?.previousClosePaise?.let { "₹" + IndianFormat.price(Paise(it)) }, m) },
        { m -> StatTile("Open", a.ranges?.open?.let(::rupeePrice), m) },
        { m -> StatTile("Day high", day?.high?.let(::rupeePrice), m) },
        { m -> StatTile("Day low", day?.low?.let(::rupeePrice), m) },
    ))
}

private const val STALE_MINUTES = 20L

/** Chart card: range picker, line or candles, averages, a reading of the touched bar (or the range's change). */
@Composable
internal fun ChartCard(a: AnalysisState, style: ChartStyle, onRange: (ChartRange) -> Unit, onStyle: (ChartStyle) -> Unit) {
    var scrub by remember(a.range, a.chart.candles.size) { mutableStateOf<Int?>(null) }
    var averages by rememberSaveable { mutableStateOf(true) }
    val candles = a.chart.candles
    VimanaCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RangeTabs(a.range, onRange)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillTabs(listOf(ChartStyle.LINE, ChartStyle.CANDLE), style, { if (it == ChartStyle.LINE) "Line" else "Candles" }, onStyle,
                    Modifier.width(150.dp))
                SmallToggle("Averages", selected = averages) { averages = !averages }
            }
            Readout(a, scrub)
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
            if (averages && !a.chart.isEmpty) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Legend("EMA 20", Ema20Color); Legend("EMA 50", Ema50Color); Legend("SMA 200", Sma200Color)
                }
            }
        }
    }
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

/**
 * A desk range bar: a thin track with a marker where the price sits, the share of the range on the right, and the low
 * and high under it. Shows "Unavailable" with the reason when the stored data can't support the range.
 */
@Composable
internal fun RangeBar(label: String, r: RangePosition?, missingReason: String) {
    val scheme = MaterialTheme.colorScheme
    val fraction = r?.fraction
    val description = if (r == null) "$label unavailable. $missingReason" else
        "$label: low ${rupeePrice(r.low)}, high ${rupeePrice(r.high)}" + (fraction?.let { ", price at ${(it * 100).roundToInt()}% of the range" } ?: "")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(if (r == null) "Unavailable" else fraction?.let { "${(it * 100).roundToInt()}% of range" } ?: "No range yet",
                style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = scheme.onSurfaceVariant)
        }
        val track = scheme.surfaceContainerHighest
        val marker = scheme.onSurface
        val ring = LocalVimanaColors.current.cardFill
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val y = size.height / 2
            val h = 4.dp.toPx()
            drawRoundRect(track, topLeft = Offset(0f, y - h / 2), size = Size(size.width, h), cornerRadius = CornerRadius(h / 2))
            if (fraction != null) {
                val x = (size.width * fraction.toFloat()).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                drawRoundRect(marker.copy(alpha = FILL_ALPHA), topLeft = Offset(0f, y - h / 2), size = Size(x, h), cornerRadius = CornerRadius(h / 2))
                drawCircle(ring, radius = 6.dp.toPx(), center = Offset(x, y))
                drawCircle(marker, radius = 4.5.dp.toPx(), center = Offset(x, y))
            }
        }
        if (r != null) {
            Row {
                Text("L ${rupeePrice(r.low)}", style = MaterialTheme.typography.labelSmall.merge(NumberStyle), color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                Text("H ${rupeePrice(r.high)}", style = MaterialTheme.typography.labelSmall.merge(NumberStyle), color = scheme.onSurfaceVariant)
            }
        } else {
            Text(missingReason, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

private const val FILL_ALPHA = 0.35f
private fun rupeePrice(x: Double) = "₹" + IndianFormat.price(Paise(kotlin.math.round(x * PAISE_PER_RUPEE).toLong()))

private const val PAISE_PER_RUPEE = 100.0
private fun signed(x: Double) = IndianFormat.rupees(
    Paise(kotlin.math.round(x * PAISE_PER_RUPEE).toLong()), signed = true,
)

@Composable
private fun RangeTabs(selected: ChartRange, onRange: (ChartRange) -> Unit) {
    PillTabs(ChartRange.entries, selected, { it.label }, onRange)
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

/** "Your P&L today" (or the last session's, with its date) from the accounting engine; nothing when there are no positions or it is unknown. */
@Composable
private fun MyPnlChip(my: MyPnl?) {
    val p = my?.amount ?: return
    val colors = LocalVimanaColors.current
    Pill("Your P&L ${my.day} " + IndianFormat.rupees(p, showPaise = false, signed = true),
        if (p.value >= 0) colors.gain else colors.loss, if (p.value >= 0) colors.gainSoft else colors.lossSoft)
}
