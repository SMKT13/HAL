package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.core.portfolio.Settlement
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.core.money.Paise
import kotlin.math.roundToLong
import kotlin.math.abs
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import `in`.smkt.vimana.core.risk.HedgeFinder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.common.MoneyRow
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun RolloverCard(p: PortfolioState) {
    SectionCard("Rollover planner") {
        p.rollovers.forEach { r ->
            Text("${r.position.instrument.label}: ${r.daysToExpiry} day(s) to expiry", style = MaterialTheme.typography.bodyMedium)
            Note(Settlement.note(r.position))
            if (r.farExpiry == null || r.spread == null) {
                Note("Near or far month futures price unavailable, so the roll cannot be priced.")
            } else {
                ValueRow("Near month (${month(r.position.instrument.expiry!!)})", px(r.nearPrice))
                ValueRow("Far month (${month(r.farExpiry)})", px(r.farPrice))
                ValueRow("Roll spread (far − near)", px(r.spread))
                MoneyRow("Roll cost for ${kotlin.math.abs(r.position.netQty)} qty", r.cost?.let { -it })
                if (r.timesDiffer) {
                    Text("These prices are from different times (near ${clock(r.nearAtMillis!!)}, far ${clock(r.farAtMillis!!)}), so the roll cost " +
                        "may be off. Refresh, or check both prices with your broker. The far month trades less often.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Note("Excludes brokerage and charges for the two legs.")
            }
        }
    }
}

private fun clock(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(IST).format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH))

private fun month(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH))

@Composable
internal fun ExpiredCard(expired: List<Position>, onSettle: (Position) -> Unit) {
    SectionCard("Expired, awaiting settlement") {
        expired.forEach { pos ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${pos.netQty} × ${pos.instrument.label}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                CardAction(onClick = { onSettle(pos) }) { Text("Settle") }
            }
        }
        Note("Enter the final settlement price of HAL to close these at expiry value.")
    }
}

/** Your hedge and, below it, other ways to hedge (one card since 1.13.0; it was "Hedge" plus "Hedge finder"). */
@Composable
internal fun HedgeCard(p: PortfolioState) {
    SectionCard("Hedge") {
        p.hedge?.let { h ->
            h.gap?.let {
                Text(gapSentence(it), style = MaterialTheme.typography.bodyMedium, color = LocalVimanaColors.current.warning)
            }
            ValueRow("Exposure (futures/equity qty)", h.exposureQty.toString())
            ValueRow("Hedged / unhedged qty", "${h.hedgedQty} / ${h.unhedgedQty}")
            ValueRow("Coverage", h.coveragePct?.let { "%.0f%%".format(Locale.ROOT, it) })
            MoneyRow("Hedge premium paid", h.hedgePremium, signed = false)
            MoneyRow("Hedge value now", h.hedgeValue, signed = false)
            ValueRow("Maximum expiry loss", bound(h.maxExpiryLoss))
            ValueRow("Maximum expiry profit", bound(maxProfit(p)))
            MoneyRow("Further downside from now", h.conditionalDownside?.let { -it })
            ValueRow("Expiry break-even", if (h.breakEvens.isEmpty()) "None" else h.breakEvens.joinToString { IndianFormat.price(it) })
            if (p.recovery.isNotEmpty()) ValueRow("Lifetime recovery price", p.recovery.joinToString { IndianFormat.price(it) })
            if (h.mixedExpiries) Note("Positions have different expiries; expiry figures assume one common settlement price.")
            ExpiryPayoffChart(p)
        }
        p.finder?.let { f ->
            if (p.hedge != null) HorizontalDivider()
            HedgeAlternatives(f)
        }
    }
}

@Composable
private fun HedgeAlternatives(f: HedgeFinder.Result) {
    var open by rememberSaveable { mutableStateOf(false) }
    Text("Other ways to hedge", style = MaterialTheme.typography.titleSmall)
    if (f.alternatives.isEmpty()) { Note(f.reason ?: "No alternatives."); return }
    CardAction(onClick = { open = !open }) { Text(if (open) "Hide alternatives" else "Show ${f.alternatives.size} alternatives") }
    if (!open) return
    f.alternatives.forEach { a ->
        HorizontalDivider()
        Text("${a.label}: buy ${a.qty} ${a.instrument.label} @ ${px(a.premiumPerUnit)}", style = MaterialTheme.typography.bodyMedium)
        ValueRow("Cost", rs(a.cost))
        ValueRow("Protection starts", "${px(a.instrument.strike)} (${IndianFormat.percent(a.protectionDistancePct, 1)})")
        ValueRow("Coverage", "%.0f%%".format(Locale.ROOT, a.coveragePct))
        ValueRow("Break-even", a.breakEvens.joinToString { IndianFormat.price(it) }.ifEmpty { "None" })
        ValueRow("Maximum expiry loss", bound(a.maxExpiryLoss))
        ValueRow("P&L at −20% (without → with)", "${rs(a.lossAtAdverse20Before)} → ${rs(a.lossAtAdverse20After)}")
        Note(a.tradeOff)
    }
    f.assumptions.forEach { Note("• $it") }
}

@Composable
internal fun StressCard(p: PortfolioState) {
    val r = p.stress!!
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard("Stress test", trailing = p.underlyingLabel?.let { "$it ${px(p.underlyingPrice)}" }) {
        CardAction(onClick = { open = !open }) { Text(if (open) "Hide scenarios" else "Show −20% to +20% scenarios") }
        if (!open) return@SectionCard
        Row(Modifier.fillMaxWidth()) {
            listOf("Move", "Price", "Expiry", "Now*", "+7 days*").forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        r.rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text("${if (row.movePct > 0) "+" else ""}${row.movePct}%", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text("%,.0f".format(Locale.ROOT, row.underlying.rupees), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.merge(NumberStyle))
                listOf(row.expiryPnl, row.nowPnl, row.sevenDayPnl).forEach { v ->
                    Text(v?.let { IndianFormat.rupees(it, showPaise = false) }?.replace("₹", "") ?: "–", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = pnlColor(v))
                }
            }
        }
        Note("* Theoretical estimates, not market prices.")
        r.assumptions.forEach { Note("• $it") }
    }
}

/**
 * The rupee value of a net delta at the underlying price, e.g. "≈ −₹4.5 L notional": the sign goes before ₹, as in every
 * other amount (it used to read "≈ ₹−4.5 L").
 */
internal fun notionalText(delta: Double, underlying: Paise): String {
    val rupees = (delta * underlying.value / PAISE_PER_RUPEE).roundToLong()
    return "≈ " + (if (rupees < 0) IndianFormat.MINUS else "") + "₹" + IndianFormat.compact(abs(rupees)) + " notional"
}

private const val PAISE_PER_RUPEE = 100.0
