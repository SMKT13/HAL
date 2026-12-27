package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.analysis.RangePosition
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketClock
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.upstox.LiveFeed
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.RollingText
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/** The price at the top of Market: name and session, price and day change, then where it sits in the day and the year. */
@Composable
internal fun PriceHero(a: AnalysisState, live: LiveFeed.Status, connected: Boolean, feedMarketStatus: String?, holidays: Map<LocalDate, String>? = null) {
    val colors = LocalVimanaColors.current
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Hindustan Aeronautics", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val now = ZonedDateTime.now(IST)
            val session = feedMarketStatus?.let { MarketClock.fromFeed(it) }
                ?: MarketClock.session(now, holidays).label
            val open = session.startsWith("Open", ignoreCase = true)
            val unsure = if (MarketCalendar.holidaysKnown(now.toLocalDate(), holidays)) "" else ", holidays not known"
            val byClock = if (feedMarketStatus != null) "" else ", by the clock$unsure"
            Pill(
                (if (connected && live.state == LiveFeed.State.LIVE) "● Live · " else "") + session,
                if (open) colors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                if (open) colors.gainSoft else MaterialTheme.colorScheme.surfaceContainerHigh,
                Modifier.semantics { contentDescription = "Market $session$byClock" },
            )
        }
        PriceLines(a.quotes[MarketKeys.SPOT], holidays)
        RangeBar("Day", a.ranges?.day, "No bars from today's session yet.")
        RangeBar("52 weeks", a.ranges?.week52, "Needs a year of daily prices.")
    }
}

/** Big price, the day's change with an arrow, and where and when the price came from. */
@Composable
private fun PriceLines(spot: QuoteEntity?, holidays: Map<LocalDate, String>?) {
    val colors = LocalVimanaColors.current
    val priceText = spot?.let { "₹" + IndianFormat.price(Paise(it.lastPaise)) }
    val last = spot?.let { it.lastPaise / PAISE_PER_RUPEE }
    val prev = spot?.previousClosePaise?.takeIf { it != 0L }?.let { it / PAISE_PER_RUPEE }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        RollingText(spot?.lastPaise, priceText ?: "Price unavailable",
            style = if (priceText != null) MaterialTheme.typography.headlineLarge.merge(NumberStyle) else MaterialTheme.typography.headlineSmall,
            color = if (priceText != null) MaterialTheme.colorScheme.onSurface else colors.stale)
        if (last != null && prev != null) {
            val change = last - prev
            Text(signed(change) + " (" + IndianFormat.percent(change / prev * 100) + ")",
                style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = signColor(change))
        }
    }
    if (spot == null) { Note("No price yet. Tap Refresh below."); return }
    val stale = Duration.between(Instant.ofEpochMilli(spot.asOfMillis), Instant.now()) > Duration.ofMinutes(STALE_MINUTES)
    val day = if (prev != null) moveDay(spot.asOfMillis, LocalDate.now(IST), holidays) else ""
    Text(day + stamp(spot.source, spot.asOfMillis) + if (stale) " · stale" else "",
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private const val STALE_MINUTES = 20L

/**
 * One range on one line: its name, the low, a thin track with a marker where the price sits, and the high. With no data it says why
 * instead of drawing an empty track.
 */
@Composable
internal fun RangeBar(label: String, r: RangePosition?, missingReason: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val fraction = r?.fraction
    val description = if (r == null) "$label range unavailable. $missingReason" else
        "$label range: low ${rupeePrice(r.low)}, high ${rupeePrice(r.high)}" +
            (fraction?.let { ", price at ${(it * 100).roundToInt()}% of the range" } ?: "")
    val small = MaterialTheme.typography.labelMedium
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = small, color = muted, maxLines = 1, modifier = Modifier.width(64.dp))
        if (r == null) {
            Text(missingReason, style = small, color = muted, modifier = Modifier.weight(1f))
            return@Row
        }
        Text(whole(r.low), style = small.merge(NumberStyle), color = muted, maxLines = 1)
        RangeTrack(fraction, Modifier.weight(1f))
        Text(whole(r.high), style = small.merge(NumberStyle), color = muted, maxLines = 1)
    }
}

@Composable
private fun RangeTrack(fraction: Double?, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val marker = MaterialTheme.colorScheme.onSurface
    val ring = LocalVimanaColors.current.backdrop
    Canvas(modifier.height(12.dp)) {
        val y = size.height / 2
        val h = 4.dp.toPx()
        drawRoundRect(track, topLeft = Offset(0f, y - h / 2), size = Size(size.width, h), cornerRadius = CornerRadius(h / 2))
        if (fraction != null) {
            val x = (size.width * fraction.toFloat()).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
            drawCircle(ring, radius = 6.dp.toPx(), center = Offset(x, y))
            drawCircle(marker, radius = 4.5.dp.toPx(), center = Offset(x, y))
        }
    }
}

private fun whole(x: Double) = IndianFormat.group(Math.round(x))
internal fun rupeePrice(x: Double) = "₹" + IndianFormat.price(Paise(kotlin.math.round(x * PAISE_PER_RUPEE).toLong()))

private const val PAISE_PER_RUPEE = 100.0
internal fun signed(x: Double) = IndianFormat.rupees(
    Paise(kotlin.math.round(x * PAISE_PER_RUPEE).toLong()), signed = true,
)
