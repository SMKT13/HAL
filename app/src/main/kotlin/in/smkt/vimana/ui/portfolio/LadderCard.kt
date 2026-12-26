package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.HedgeGap
import `in`.smkt.vimana.core.risk.PriceLadder
import `in`.smkt.vimana.core.risk.PriceLadder.Floor
import `in`.smkt.vimana.core.risk.PriceLadder.Mark
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** A contract in plain words: "Futures 23 Feb", "5200 put 25 Jan", "HAL shares". */
internal fun plainName(i: Instrument): String {
    val expiry = i.expiry?.format(DAY_MONTH).orEmpty()
    val other = if (i.underlying == MarketKeys.UNDERLYING) "" else i.underlying + " "
    return when (i.type) {
        InstrumentType.EQUITY -> "${i.underlying} shares"
        InstrumentType.FUTURE -> "$other${if (other.isEmpty()) "Futures" else "futures"} $expiry"
        InstrumentType.CALL -> "$other${strikeText(i)} call $expiry"
        InstrumentType.PUT -> "$other${strikeText(i)} put $expiry"
    }
}

private fun strikeText(i: Instrument): String {
    val p = i.strike?.value ?: 0
    return "${p / PAISE}" + if (p % PAISE != 0L) "." + (p % PAISE).toString().padStart(2, '0') else ""
}

/** "2 lots", or "40 shares" for shares and quantities that are not whole lots. */
internal fun sizeText(i: Instrument, signedQty: Int): String {
    val q = abs(signedQty)
    return if (i.type == InstrumentType.EQUITY) "$q ${if (q == 1) "share" else "shares"}" else {
        val lots = q.toDouble() / i.lotSize
        "%.2f".format(Locale.ROOT, lots).trimEnd('0').trimEnd('.') + if (lots == 1.0) " lot" else " lots"
    }
}

/** The ladder for the open HAL legs. The price is HAL's spot, which is what contracts settle against; the future if there is none. */
internal fun ladderOf(p: PortfolioState, trend: TrendSignal?): PriceLadder? {
    // The warning line only means something while the book is long, the trend is up and the prices are fresh.
    val warning = trend?.takeIf { !it.stale && it.exposure == TrendSignal.Exposure.LONG }?.warningLine?.let(Paise::ofRupees)
    return PriceLadder.of(p.payoff?.legs.orEmpty(), p.spotPrice ?: p.underlyingPrice, p.recovery, warning,
        toRecover = p.summary.lifetimeRealised.takeIf { it.value < 0 }?.let { -it })
}

internal fun markText(m: Mark, floor: Floor): String = when (m) {
    Mark.Recovered -> "All losses recovered"
    Mark.BreakEven -> "You break even"
    is Mark.Entry -> "You ${if (m.signedQty > 0) "bought" else "sold"} ${sizeText(m.instrument, m.signedQty)}"
    Mark.Now -> "HAL now"
    Mark.Warning -> "Trend warning line"
    is Mark.Strike -> "${strikeText(m.instrument)} ${if (m.instrument.type == InstrumentType.PUT) "put" else "call"} starts"
    Mark.Worst -> if (floor == Floor.STOPS_BELOW) "Loss stops here" else "Largest loss"
}

/** What the bottom of the ladder means, in one sentence. */
internal fun floorText(l: PriceLadder, gap: HedgeGap?): String = when (l.floor) {
    Floor.STOPS_BELOW -> if (gap != null) "This floor holds until ${gap.hedgeEnds.format(DAY_MONTH)}." else "Below that you lose no more."
    Floor.STOPS_ELSEWHERE -> "You can lose no more than that."
    Floor.GROWS_TO_ZERO -> "There is no floor: the loss keeps growing as HAL falls."
    Floor.NO_LIMIT_UP -> "There is no limit: the loss keeps growing as HAL rises."
    Floor.NO_LOSS -> "No price gives a loss."
}

/** "Where you stand": what the open legs make or lose if HAL ends at each price that matters, highest first. */
@Composable
internal fun LadderCard(p: PortfolioState, trend: TrendSignal?) {
    val ladder = remember(p.payoff, p.spotPrice, p.underlyingPrice, p.recovery, trend) { ladderOf(p, trend) }
    if (ladder == null) {
        if (p.legs.isNotEmpty()) SectionCard(LADDER_TITLE) { Note("Appears once a HAL price is stored. Tap Refresh on Market.") }
        return
    }
    LadderContent(ladder, p.hedge?.gap)
}

@Composable
internal fun LadderContent(ladder: PriceLadder, gap: HedgeGap?) {
    SectionCard(LADDER_TITLE, trailing = "If HAL ends here") {
        val span = (ladder.rungs.first().price.value - ladder.rungs.last().price.value).coerceAtLeast(1)
        Column {
            ladder.rungs.forEachIndexed { i, r ->
                val above = ladder.rungs.getOrNull(i - 1)
                val below = ladder.rungs.getOrNull(i + 1)
                RungRow(r, ladder.floor, above?.let { segmentColor(it, r) }, below?.let { segmentColor(r, it) })
                // Prices further apart get a little more room, so the shape of the ladder follows the prices.
                below?.let { b ->
                    val share = (r.price.value - b.price.value).toFloat() / span
                    Spine(segmentColor(r, b), (SPREAD * share).coerceAtMost(MAX_GAP))
                }
            }
        }
        HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
        Note(floorText(ladder, gap) + " Results at expiry, before charges.")
    }
}

/** Green where both ends make money, red where either loses. */
@Composable
private fun segmentColor(high: PriceLadder.Rung, low: PriceLadder.Rung): Color {
    val c = LocalVimanaColors.current
    return (if (high.pnl.value >= 0 && low.pnl.value >= 0) c.gain else c.loss).copy(alpha = LINE_ALPHA)
}

@Composable
private fun RungRow(r: PriceLadder.Rung, floor: Floor, up: Color?, down: Color?) {
    val v = LocalVimanaColors.current
    val scheme = MaterialTheme.colorScheme
    val now = Mark.Now in r.marks
    val even = Mark.BreakEven in r.marks
    val dot = when {
        now -> scheme.onSurface
        Mark.Recovered in r.marks || even -> v.gain
        Mark.Warning in r.marks -> v.warning
        else -> scheme.onSurfaceVariant
    }
    val label = r.marks.joinToString(", ") { markText(it, floor) }
    val price = IndianFormat.group(Math.round(r.price.rupees))
    val pnl = if (r.pnl.value == 0L) "₹0" else IndianFormat.rupees(r.pnl, showPaise = false, signed = true)
    val weight = if (now) FontWeight.SemiBold else FontWeight.Normal
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(MaterialTheme.shapes.small)
            .then(if (now) Modifier.background(scheme.surfaceVariant) else Modifier)
            .clearAndSetSemantics { contentDescription = "If HAL ends at ${IndianFormat.price(r.price)}: $label, $pnl" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(price, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(PRICE_W))
        Canvas(Modifier.width(SPINE_W).fillMaxHeight().heightIn(min = RUNG_H)) {
            val x = size.width / 2
            val mid = size.height / 2
            up?.let { drawLine(it, Offset(x, 0f), Offset(x, mid), LINE_W.toPx()) }
            down?.let { drawLine(it, Offset(x, mid), Offset(x, size.height), LINE_W.toPx()) }
            drawCircle(dot, (if (now) 5.dp else 3.5.dp).toPx(), Offset(x, mid))
        }
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = weight, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        Text(pnl, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), fontWeight = FontWeight.Medium, maxLines = 1,
            color = if (r.pnl.value == 0L) scheme.onSurface else pnlColor(r.pnl), modifier = Modifier.padding(start = 8.dp, end = 6.dp))
    }
}

/** The line between two rungs. */
@Composable
private fun Spine(color: Color, height: Dp) {
    Row(Modifier.height(height), horizontalArrangement = Arrangement.Start) {
        Canvas(Modifier.padding(start = PRICE_W).width(SPINE_W).fillMaxHeight()) {
            drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), LINE_W.toPx())
        }
    }
}

internal const val LADDER_TITLE = "Where you stand"
private const val PAISE = 100L
private const val LINE_ALPHA = 0.55f
private val PRICE_W = 52.dp
private val SPINE_W = 28.dp
private val RUNG_H = 38.dp
private val LINE_W = 2.dp
private val SPREAD = 90.dp
private val MAX_GAP = 32.dp
