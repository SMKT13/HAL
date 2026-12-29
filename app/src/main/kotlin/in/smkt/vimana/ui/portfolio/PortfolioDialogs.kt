package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.core.risk.ExpiryPayoff
import `in`.smkt.vimana.core.risk.Leg
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.LocalDate
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.data.RemovalPlan
import `in`.smkt.vimana.ui.common.ErrorText
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Alignment

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default)

@Composable
fun TransactionDialog(
    onDismiss: () -> Unit,
    onSave: (TransactionDraft, String) -> List<String>,
    title: String = "Add transaction",
    initial: TransactionDraft? = null,
    reasonRequired: Boolean = false,
    intro: String? = null,
) {
    var date by rememberSaveable { mutableStateOf(initial?.date ?: LocalDate.now(IST).toString()) }
    var type by rememberSaveable { mutableStateOf(initial?.type ?: "FUT") }
    var side by rememberSaveable { mutableStateOf(initial?.side ?: "BUY") }
    var expiry by rememberSaveable { mutableStateOf(initial?.expiry ?: "") }
    var strike by rememberSaveable { mutableStateOf(initial?.strike ?: "") }
    var qty by rememberSaveable { mutableStateOf(initial?.quantity ?: "") }
    var price by rememberSaveable { mutableStateOf(initial?.price ?: "") }
    var charges by rememberSaveable { mutableStateOf(initial?.charges?.takeIf { it != "0" } ?: "") }
    var lot by rememberSaveable { mutableStateOf(initial?.lotSize ?: "") }
    var notes by rememberSaveable { mutableStateOf(initial?.notes ?: "") }
    var reason by rememberSaveable { mutableStateOf("") }
    var errors by rememberSaveable { mutableStateOf(listOf<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                intro?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("FUT", "CE", "PE", "EQ").forEach { FilterChip(type == it, { type = it }, label = { Text(it) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("BUY", "SELL").forEach { FilterChip(side == it, { side = it }, label = { Text(it) }) }
                }
                Field("Trade date (YYYY-MM-DD)", date, { date = it })
                if (type != "EQ") Field("Expiry (YYYY-MM-DD)", expiry, { expiry = it })
                if (type == "CE" || type == "PE") Field("Strike", strike, { strike = it }, number = true)
                Field("Quantity (units)", qty, { qty = it }, number = true)
                Field("Price per unit", price, { price = it }, number = true)
                Field("Brokerage and charges (total)", charges, { charges = it }, number = true)
                if (type != "EQ") Field("Lot size", lot, { lot = it }, number = true)
                Field("Notes", notes, { notes = it })
                if (reasonRequired) Field("Reason for change (required)", reason, { reason = it })
                errors.forEach { ErrorText(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                errors = onSave(TransactionDraft(date, type, MarketKeys.UNDERLYING, expiry, strike, side, qty, price, charges, lot, notes), reason.trim())
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun VoidDialog(t: TransactionEntity, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Void transaction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${t.side} ${t.quantity} ${t.instrument().label} on ${LocalDate.ofEpochDay(t.tradeEpochDay)}. It stays in the audit log but no longer counts in P&L.")
                Field("Reason (required)", reason, { reason = it })
            }
        },
        confirmButton = { TextButton(enabled = reason.isNotBlank(), onClick = { onConfirm(reason.trim()) }) { Text("Void") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun SettleDialog(p: Position, onDismiss: () -> Unit, onConfirm: (Paise, Paise) -> Unit) {
    var price by rememberSaveable { mutableStateOf("") }
    var charges by rememberSaveable { mutableStateOf("") }
    val parsed = runCatching { Paise.of(price) }.getOrNull()?.takeIf { it.value > 0 }
    val parsedCharges = if (charges.isBlank()) Paise.ZERO else runCatching { Paise.of(charges) }.getOrNull()?.takeIf { it.value >= 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settle at expiry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${p.netQty} × ${p.instrument.label}. Enter HAL's final settlement price for ${p.instrument.expiry}.")
                Text("It is on your contract note. Since 7 December 2026 it is HAL's average traded price from 15:00 to 15:30, not the day's close.",
                    style = MaterialTheme.typography.bodySmall)
                Field("Final settlement price", price, { price = it }, number = true)
                parsed?.let { Text("Settles at ${IndianFormat.price(p.instrument.intrinsicAt(it))} per unit.", style = MaterialTheme.typography.bodySmall) }
                Field("Settlement charges (optional)", charges, { charges = it }, number = true)
                Text("From your contract note: STT on exercised options or delivery, and other settlement charges. They count in realised P&L.",
                    style = MaterialTheme.typography.bodySmall)
                if (parsedCharges == null) Text("Charges must be 0 or more, with at most 2 decimals.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null && parsedCharges != null, onClick = { onConfirm(parsed!!, parsedCharges!!) }) { Text("Record") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun AdjustmentDialog(onDismiss: () -> Unit, onSave: (LocalDate, Paise, String) -> Unit) {
    var date by rememberSaveable { mutableStateOf(LocalDate.now(IST).toString()) }
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val d = TransactionDraft.pastDate(date)
    val a = runCatching { Paise.of(amount) }.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Historical realised P&L") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("For results not entered trade by trade. Use a negative amount for a loss.", style = MaterialTheme.typography.bodySmall)
                Field("Date (YYYY-MM-DD)", date, { date = it })
                if (TransactionDraft.isFuture(date)) ErrorText(TransactionDraft.FUTURE_DATE)
                Field("Net realised amount", amount, { amount = it }, number = true)
                Field("Note (required)", note, { note = it })
            }
        },
        confirmButton = { TextButton(enabled = d != null && a != null && note.isNotBlank(), onClick = { onSave(d!!, a!!, note.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Expiry payoff of the open HAL structure over ±25% of the current underlying price. */
@Composable
fun ExpiryPayoffChart(p: PortfolioState) {
    val under = p.underlyingPrice ?: return
    val legs = p.summary.valuations.map { it.position }
        .filter { it.instrument.underlying == MarketKeys.UNDERLYING && it !in p.expiredOpen }.map { Leg.from(it) }
    if (legs.isEmpty()) return
    val payoff = ExpiryPayoff(legs)
    val xs = (0..60).map { Paise.ofRupees(under.rupees * (0.75 + it * 0.5 / 60)) }
    val ys = xs.map { payoff.at(it).value.toDouble() }
    val gain = LocalVimanaColors.current.gain
    val loss = LocalVimanaColors.current.loss
    val axis = MaterialTheme.colorScheme.outline
    val marker = LocalVimanaColors.current.info
    var pick by androidx.compose.runtime.remember(legs) { androidx.compose.runtime.mutableIntStateOf(xs.size / 2) }
    Text("Expiry payoff (±25%). Touch the chart to read a price.", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    val atPick = Paise(ys[pick].toLong())
    Text("HAL at ${IndianFormat.price(xs[pick])} on expiry: ${IndianFormat.rupees(atPick, false, signed = true)}",
        style = MaterialTheme.typography.bodyMedium, color = if (atPick.value >= 0) gain else loss)
    Canvas(Modifier.fillMaxWidth().height(140.dp)
        .pointerInput(legs) {
            fun at(x: Float) = (x / size.width * (xs.size - 1)).toInt().coerceIn(xs.indices)
            detectTapGestures { pick = at(it.x) }
        }
        .pointerInput(legs) {
            fun at(x: Float) = (x / size.width * (xs.size - 1)).toInt().coerceIn(xs.indices)
            detectHorizontalDragGestures { change, _ -> pick = at(change.position.x) }
        }
        .semantics {
        contentDescription = "Expiry payoff from ${IndianFormat.price(xs.first())} to ${IndianFormat.price(xs.last())}: " +
            "${IndianFormat.rupees(Paise(ys.first().toLong()), false)} to ${IndianFormat.rupees(Paise(ys.last().toLong()), false)}"
    }) {
        val lo = minOf(ys.min(), 0.0); val hi = maxOf(ys.max(), 0.0)
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(v: Double) = (size.height - (v - lo) / span * size.height).toFloat()
        fun x(i: Int) = size.width * i / (xs.size - 1)
        drawLine(axis, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1f)
        drawLine(marker, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1f)
        drawCircle(marker, 6f, Offset(x(pick), y(ys[pick])))
        for (i in 1 until xs.size) {
            val c = if ((ys[i] + ys[i - 1]) / 2 >= 0) gain else loss
            drawLine(c, Offset(x(i - 1), y(ys[i - 1])), Offset(x(i), y(ys[i])), 4f)
        }
    }
}


/** Prefill for a new trade in an existing position: same contract, [side] chosen by the caller. */
fun draftFor(p: Position, side: String, qty: Int? = null) = TransactionDraft(
    date = LocalDate.now(IST).toString(),
    type = when (p.instrument.type) {
        InstrumentType.FUTURE -> "FUT"
        InstrumentType.CALL -> "CE"
        InstrumentType.PUT -> "PE"
        InstrumentType.EQUITY -> "EQ"
    },
    expiry = p.instrument.expiry?.toString() ?: "",
    strike = p.instrument.strike?.let { IndianFormat.price(it).replace(",", "") } ?: "",
    side = side, quantity = qty?.toString() ?: "", price = "", lotSize = p.instrument.lotSize.toString(),
)

/** Prefill for correcting a stored trade. */
fun draftFor(t: TransactionEntity): TransactionDraft {
    val i = t.instrument()
    return draftFor(Position(i, emptyList(), Paise.ZERO, Paise.ZERO, LocalDate.ofEpochDay(t.tradeEpochDay)), t.side, t.quantity).copy(
        date = LocalDate.ofEpochDay(t.tradeEpochDay).toString(),
        price = IndianFormat.price(Paise(t.pricePaise)).replace(",", ""),
        charges = IndianFormat.price(Paise(t.chargesPaise)).replace(",", ""),
        notes = t.notes,
    )
}

@Composable
fun RemovePositionDialog(plan: RemovalPlan, onDismiss: () -> Unit, onConfirm: (String, Boolean) -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    var confirmRealising by rememberSaveable { mutableStateOf(false) }
    val label = plan.trades.firstOrNull()?.instrument()?.label ?: plan.instrumentKey
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove position?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$label: voids the ${plan.trades.size} trade(s) of the current open position. Use this for entries made by mistake. " +
                    "To record that you actually exited, use Close instead, so the P&L counts.", style = MaterialTheme.typography.bodySmall)
                if (plan.keptEarlier > 0) Text("${plan.keptEarlier} earlier trade(s) on this contract belong to completed positions and are kept, so their realised P&L is unchanged.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (plan.realising.isNotEmpty()) {
                    Text("These trades in the open position already booked profit or loss. Removing them changes your realised P&L:",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    plan.realising.forEach { t ->
                        Text("• ${LocalDate.ofEpochDay(t.tradeEpochDay)} ${t.side} ${t.quantity} @ ${IndianFormat.price(Paise(t.pricePaise))}", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(confirmRealising, { confirmRealising = it })
                        Text("I understand, remove them too", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("Voided trades stay in history and the audit log.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Field("Reason (required)", reason, { reason = it })
            }
        },
        confirmButton = {
            TextButton(enabled = reason.isNotBlank() && plan.trades.isNotEmpty() && (plan.realising.isEmpty() || confirmRealising),
                onClick = { onConfirm(reason.trim(), confirmRealising) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun CarriedLossDialog(
    current: Paise?,
    currentDate: LocalDate?,
    /** Count and total of realised P&L already recorded before a date (possible double counting). */
    realisedBefore: (LocalDate) -> Pair<Int, Paise>,
    onDismiss: () -> Unit,
    onSave: (LocalDate, Paise, String) -> Unit,
) {
    var amount by rememberSaveable { mutableStateOf(current?.let { IndianFormat.price(it).replace(",", "") } ?: "") }
    // Editing keeps the original date; it changes only if the owner edits this field.
    var date by rememberSaveable { mutableStateOf((currentDate ?: LocalDate.now(IST)).toString()) }
    var note by rememberSaveable { mutableStateOf("") }
    val a = runCatching { Paise.of(amount.removePrefix("-")) }.getOrNull()?.takeIf { it.value > 0 }
    val d = TransactionDraft.pastDate(date)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (current == null) "Set lifetime loss" else "Update lifetime loss") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Your total net loss so far, after charges, that is not already entered as trades here. Vimana tracks everything you realise from this date towards getting it back to zero.",
                    style = MaterialTheme.typography.bodySmall)
                Field("Loss so far (₹, positive)", amount, { amount = it }, number = true)
                Field("As of date (YYYY-MM-DD)", date, { date = it })
                if (TransactionDraft.isFuture(date)) ErrorText(TransactionDraft.FUTURE_DATE)
                Field("Note (optional, e.g. broker P&L to Nov 2026)", note, { note = it })
                d?.let(realisedBefore)?.takeIf { it.first > 0 }?.let { (n, total) ->
                    Text("Already recorded here before this date: $n realised entr${if (n == 1) "y" else "ies"} totalling ${IndianFormat.rupees(total, showPaise = false, signed = true)}. " +
                        "Leave those out of the figure above, or they are counted twice.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (current != null) Text("Saving replaces the earlier figure; the old one stays in the audit log.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = a != null && d != null, onClick = { onSave(d!!, a!!, note.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
