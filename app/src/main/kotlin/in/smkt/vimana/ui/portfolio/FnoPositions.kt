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
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.journal.FinancialYear
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.LegView
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.common.MoneyRow
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.util.Locale
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.risk.ExpiryPayoff
import `in`.smkt.vimana.core.risk.Leg
import `in`.smkt.vimana.data.export.CsvExports
import `in`.smkt.vimana.ui.common.CsvExportButton
import `in`.smkt.vimana.ui.common.ErrorText

internal fun sourceLabel(sources: Set<String>) = sources.joinToString(" + ") {
    when (it) { "BROKER" -> "Broker"; "CSV" -> "Manual (CSV)"; "SAMPLE" -> "Sample"; else -> "Manual" }
}.ifEmpty { "Manual" }

internal fun deltaText(d: Double?) = d?.let { IndianFormat.signed(it, 1) }

/** Net delta of the HAL legs, and margin status. */
@Composable
internal fun ExposureCard(p: PortfolioState) {
    if (p.legs.isEmpty()) return
    SectionCard("Exposure") {
        val lot = p.legs.firstOrNull()?.position?.instrument?.lotSize ?: 1
        ValueRow("Net delta (HAL units)", deltaText(p.netDelta) ?: "Unavailable")
        p.netDelta?.let { ValueRow("Net delta (lots of $lot)", IndianFormat.signed(it / lot)) }
        Note("Sum of each leg's delta × quantity. Futures count 1 per unit; options use Black-76 with the chain's IV. Tap a position for its formula.")
        ValueRow("Net gamma (per ₹1 move)", p.netGamma?.let { IndianFormat.signed(it, 4) } ?: "Unavailable")
        ValueRow("Net theta (₹ per day)", p.netTheta?.let(::rs) ?: "Unavailable")
        ValueRow("Net vega (₹ per vol point)", p.netVega?.let(::rs) ?: "Unavailable")
        Note("Black-76 at rate 0, summed over legs (per-unit value × signed quantity). Theta is one calendar day of decay; vega is a 1-point IV change.")
        MoneyRow("Premium paid (open long options)", p.summary.investedPremium, signed = false)
        MoneyRow("Futures notional at entry", p.futuresNotional, signed = false)
        ValueRow("Estimated margin", "Unavailable")
        Note("No permitted margin source is connected (your Upstox Analytics token is read-only market data), so margin is not estimated.")
    }
}

/** Leg details for the position sheet: every number with its formula. */
@Composable
internal fun LegDetails(v: LegView) {
    ValueRow("Source", sourceLabel(v.sources))
    ValueRow("Entry (average)", v.entry?.let(IndianFormat::price))
    ValueRow("Mark", v.mark?.let { IndianFormat.price(it) + if (v.markFromEarlierDay) " (earlier day)" else "" } ?: "No price")
    if (v.markFromEarlierDay) Note("No trade today: the mark is the last traded price from an earlier day.")
    val pct = v.mtmPct?.let { " (" + IndianFormat.percent(it) + ")" } ?: ""
    ValueRow("MTM", v.mtm?.let { IndianFormat.rupees(it, showPaise = false, signed = true) + pct },
        v.mtm?.let { pnlColor(it) })
    Note("MTM = (mark − entry) × quantity for a long, reversed for a short; % of the open cost.")
    ValueRow("Delta", deltaText(v.delta) ?: "Unavailable")
    Note(v.deltaFormula)
    val fmt = IndianFormat
    ValueRow("Gamma / theta / vega", v.gamma?.let {
        fmt.signed(it, GAMMA_DECIMALS) + " / ₹" + fmt.signed(v.theta ?: 0.0, 0) + " / ₹" + fmt.signed(v.vega ?: 0.0, 0)
    } ?: "Unavailable")
    Note(v.greeksFormula)
}

/** Price alerts linked to legs; ones that no longer match a position are flagged. */
@Composable
internal fun AlertsCard(p: PortfolioState, onRemove: (Long) -> Unit) {
    if (p.alerts.isEmpty()) return
    SectionCard("Price alerts", trailing = "${p.alerts.size}") {
        p.alerts.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("HAL ${if (a.direction == "ABOVE") "above" else "below"} ${IndianFormat.price(Paise(a.levelPaise))} · ${Instrument.labelOf(a.legKey)}",
                        style = MaterialTheme.typography.bodyMedium)
                    val issue = p.alertIssues[a.id]
                    when {
                        issue != null -> Text("No longer matches a position: $issue", color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        a.firedAtMillis != null -> Text("Triggered", style = MaterialTheme.typography.bodySmall)
                        else -> Text("Active", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                CardAction(onClick = { onRemove(a.id) }) { Text("Remove") }
            }
        }
    }
}

/** Best expiry outcome of the open HAL legs (expired legs left out). */
internal fun maxProfit(p: PortfolioState) = ExpiryPayoff(
    p.legs.filter { it.position.instrument.underlying == MarketKeys.UNDERLYING && it.position !in p.expiredOpen }
        .map { Leg.from(it.position) },
).maxProfit()

/** Second line of a position row: source, MTM % and delta. */
@Composable
internal fun LegLine(p: PortfolioState, key: String) {
    val l = p.legs.firstOrNull { it.position.instrument.key == key } ?: return
    Text(listOfNotNull(sourceLabel(l.sources), l.mtmPct?.let { IndianFormat.percent(it) }, deltaText(l.delta)?.let { "Δ $it" })
        .joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Sample (demo) trades, kept out of every total, with one-tap clearing. */
@Composable
internal fun SamplesCard(p: PortfolioState, onClear: () -> Unit) {
    if (p.samples.isEmpty()) return
    SectionCard("Sample data", trailing = "${p.samples.size} rows") {
        Note("Sample rows are not real trades. They are excluded from positions, P&L, hedge and alerts.")
        CardAction(onClick = onClear) { Text("Clear samples") }
    }
}

/** Realised P&L: square-offs, partial exits, rollovers and expiry settlements, net of charges. */
private val LEDGER_DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH)

@Composable
internal fun RealisedCard(p: PortfolioState, year: FinancialYear? = null) {
    val rows = if (year == null) p.realised else p.realised.filter { FinancialYear.of(it.date) == year }
    if (rows.isEmpty()) return
    SectionCard("Realised ledger", trailing = IndianFormat.rupees(Paise(rows.sumOf { it.net.value }), showPaise = false, signed = true)) {
        Note("Net = gross − charges for each closing trade, matched by your cost method in the accounting engine.")
        CsvExportButton(if (year == null) "Export ledger (CSV)" else "Export every year (CSV)", "vimana-realised-${p.today}.csv") {
            CsvExports.realised(p.realised)
        }
        rows.forEach { r ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${r.date.format(LEDGER_DAY)} · ${r.kind.label} · ${r.instrumentLabel} · ${r.qty} qty", style = MaterialTheme.typography.bodyMedium)
                Text("Gross ${IndianFormat.rupees(r.gross, signed = true)} − charges ${IndianFormat.rupees(r.charges)} = " +
                    IndianFormat.rupees(r.net, signed = true), style = MaterialTheme.typography.bodySmall, color = pnlColor(r.net))
            }
        }
    }
}

/** New price alert on a leg. Returns an error message from [onSave], or null when saved. */
@Composable
internal fun AlertDialog(legLabel: String, startAbove: Boolean = false, onDismiss: () -> Unit, onSave: (Boolean, String, String) -> String?) {
    var above by rememberSaveable { mutableStateOf(startAbove) }
    var price by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Price alert for $legLabel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Alerts when HAL's spot price crosses the level. Linked to this position; flagged if the position is closed or changed.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !above, onClick = { above = false }, label = { Text("Falls below") })
                    FilterChip(selected = above, onClick = { above = true }, label = { Text("Rises above") })
                }
                OutlinedTextField(price, { price = it }, label = { Text("HAL price (₹)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true)
                error?.let { ErrorText(it) }
            }
        },
        confirmButton = { TextButton(onClick = { error = onSave(above, price, note) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val PAISE = 100.0
private const val GAMMA_DECIMALS = 4
private fun rs(x: Double) = IndianFormat.rupees(Paise(Math.round(x * PAISE)), showPaise = false, signed = true)

