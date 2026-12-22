package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.ui.common.LabelValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.PositionValuation
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.portfolio.LegReturn
import `in`.smkt.vimana.core.portfolio.LegReturns
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import kotlin.math.abs
import java.util.Locale

/**
 * "How your legs are doing" (desk layout): the best leg if it is making money, the worst if it is losing, then every
 * priced leg ranked by return on what it cost to open. Unpriced legs are counted, never guessed.
 */
@Composable
internal fun LegsCard(p: PortfolioState) {
    val byKey = p.summary.valuations.associateBy { it.position.instrument.key }
    val r = LegReturns.of(p.summary.valuations.map { Triple(it.position.instrument.key, it.unrealisedGross, it.position.openCost) })
    if (r.ranked.isEmpty()) return
    SectionCard("How your legs are doing", trailing = IndianFormat.rupees(r.total, showPaise = false, signed = true)) {
        Text(
            "${r.ahead} ahead, ${r.behind} behind across ${r.ranked.size} priced ${if (r.ranked.size == 1) "leg" else "legs"}" +
                if (r.unpriced > 0) " · ${r.unpriced} without a price left out" else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        r.top?.let { t -> byKey[t.key]?.let { Highlight("↗ Top performing", t, it, LocalVimanaColors.current.gain) } }
        r.weakest?.let { w -> byKey[w.key]?.let { Highlight("↘ Underperforming", w, it, LocalVimanaColors.current.loss) } }
        if (r.ranked.size > 1) {
            HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
            Text("ALL PRICED LEGS BY RETURN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val scale = r.ranked.maxOf { abs(it.returnPct) }.takeIf { it > 0 } ?: 1.0
            r.ranked.forEach { leg -> byKey[leg.key]?.let { RankedRow(leg, it, scale) } }
        }
        Note("Return = unrealised P&L before charges ÷ what the leg cost to open (premium, or futures value at entry).")
    }
}

/** Long/Short and the contract, e.g. "Long HAL FUT 7 JAN". */
private fun legName(v: PositionValuation) =
    (if (v.position.isLong) "Long " else "Short ") + v.position.instrument.label.replace(EXPIRY_DATE, " $1\u00A0$2")

/** Keeps an expiry like "7 JAN" on one line when the name wraps. */
private val EXPIRY_DATE = Regex(" (\\d{1,2}) ([A-Z]{3})$")

@Composable
private fun Highlight(title: String, leg: LegReturn, v: PositionValuation, color: Color) {
    val shape = MaterialTheme.shapes.medium
    val pos = v.position
    val lots = abs(pos.netQty).toDouble() / pos.instrument.lotSize
    val lotsText = "%.2f".format(Locale.ROOT, lots).trimEnd('0').trimEnd('.') + if (lots == 1.0) " lot" else " lots"
    val path = listOfNotNull(pos.avgPriceRupees?.let { "₹" + "%,.2f".format(Locale.ROOT, it) },
        v.price?.let { "₹" + IndianFormat.price(it) }).joinToString(" → ")
    val pct = IndianFormat.percent(leg.returnPct)
    val money = IndianFormat.rupees(leg.pnl, showPaise = false, signed = true)
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(color.copy(alpha = TINT_ALPHA))
            .border(1.dp, color.copy(alpha = BORDER_ALPHA), shape)
            .padding(12.dp)
            .clearAndSetSemantics { contentDescription = "$title: ${legName(v)}, $pct, $money" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                // The whole contract name, on two lines if the phone is narrow; only the prices are in mono.
                Text(legName(v), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Text(buildAnnotatedString {
                    append("$lotsText · ")
                    withStyle(NumberStyle.toSpanStyle()) { append(path) }
                }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(pct, style = MaterialTheme.typography.titleMedium.merge(NumberStyle), color = color)
                Text(money, style = MaterialTheme.typography.labelSmall.merge(NumberStyle), color = color)
            }
        }
        Bar(abs(leg.returnPct) / FULL_BAR_PCT, color)
    }
}

/** One leg in the ranking: name, P&L and return, and a bar either side of zero sized against the largest return. */
@Composable
private fun RankedRow(leg: LegReturn, v: PositionValuation, scale: Double) {
    val colors = LocalVimanaColors.current
    val color = if (leg.pnl.value >= 0) colors.gain else colors.loss
    val pct = IndianFormat.percent(leg.returnPct)
    val money = IndianFormat.rupees(leg.pnl, showPaise = false, signed = true)
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${legName(v)}, $pct, $money" },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Name and figures side by side when they fit, figures under the name when they don't: nothing is cut off.
        LabelValue(
            label = { Text(legName(v), style = MaterialTheme.typography.labelMedium) },
            value = { Text("$money · $pct", style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = color, maxLines = 1) },
        )
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        val axis = MaterialTheme.colorScheme.outline
        val share = (leg.returnPct / scale).toFloat().coerceIn(-1f, 1f)
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val mid = size.width / 2
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, size = size, cornerRadius = r)
            val w = mid * abs(share)
            drawRoundRect(color, topLeft = Offset(if (share >= 0) mid else mid - w, 0f), size = Size(w, size.height), cornerRadius = r)
            drawLine(axis, Offset(mid, -2f), Offset(mid, size.height + 2f), 2f)
        }
    }
}

@Composable
private fun Bar(fraction: Double, color: Color) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, size = size, cornerRadius = r)
        drawRoundRect(color, size = Size(size.width * fraction.toFloat().coerceIn(0f, 1f), size.height), cornerRadius = r)
    }
}

private const val TINT_ALPHA = 0.08f
private const val BORDER_ALPHA = 0.45f
/** A return of 100% (either way) fills the highlight bar. */
private const val FULL_BAR_PCT = 100.0
