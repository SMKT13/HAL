package `in`.smkt.vimana.ui.portfolio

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

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default)

@Composable
fun TransactionDialog(onDismiss: () -> Unit, onSave: (TransactionDraft) -> List<String>) {
    var date by rememberSaveable { mutableStateOf(LocalDate.now(IST).toString()) }
    var type by rememberSaveable { mutableStateOf("FUT") }
    var side by rememberSaveable { mutableStateOf("BUY") }
    var expiry by rememberSaveable { mutableStateOf("") }
    var strike by rememberSaveable { mutableStateOf("") }
    var qty by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var charges by rememberSaveable { mutableStateOf("") }
    var lot by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var errors by rememberSaveable { mutableStateOf(listOf<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add transaction") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                errors.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                errors = onSave(TransactionDraft(date, type, MarketKeys.UNDERLYING, expiry, strike, side, qty, price, charges, lot, notes))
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
fun SettleDialog(p: Position, onDismiss: () -> Unit, onConfirm: (Paise) -> Unit) {
    var price by rememberSaveable { mutableStateOf("") }
    val parsed = runCatching { Paise.of(price) }.getOrNull()?.takeIf { it.value > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settle at expiry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${p.netQty} × ${p.instrument.label}. Enter HAL's final settlement price for ${p.instrument.expiry}.")
                Field("Final settlement price", price, { price = it }, number = true)
                parsed?.let { Text("Settles at ${IndianFormat.price(p.instrument.intrinsicAt(it))} per unit.", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(enabled = parsed != null, onClick = { onConfirm(parsed!!) }) { Text("Record") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun AdjustmentDialog(onDismiss: () -> Unit, onSave: (LocalDate, Paise, String) -> Unit) {
    var date by rememberSaveable { mutableStateOf(LocalDate.now(IST).toString()) }
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val d = TransactionDraft.parseDate(date)
    val a = runCatching { Paise.of(amount) }.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Historical realised P&L") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("For results not entered trade by trade. Use a negative amount for a loss.", style = MaterialTheme.typography.bodySmall)
                Field("Date (YYYY-MM-DD)", date, { date = it })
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
    val marker = MaterialTheme.colorScheme.primary
    Text("Expiry payoff (±25%)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(Modifier.fillMaxWidth().height(140.dp).semantics {
        contentDescription = "Expiry payoff from ${IndianFormat.price(xs.first())} to ${IndianFormat.price(xs.last())}: " +
            "${IndianFormat.rupees(Paise(ys.first().toLong()), false)} to ${IndianFormat.rupees(Paise(ys.last().toLong()), false)}"
    }) {
        val lo = minOf(ys.min(), 0.0); val hi = maxOf(ys.max(), 0.0)
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(v: Double) = (size.height - (v - lo) / span * size.height).toFloat()
        fun x(i: Int) = size.width * i / (xs.size - 1)
        drawLine(axis, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1f)
        drawLine(marker, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1f)
        for (i in 1 until xs.size) {
            val c = if ((ys[i] + ys[i - 1]) / 2 >= 0) gain else loss
            drawLine(c, Offset(x(i - 1), y(ys[i - 1])), Offset(x(i), y(ys[i])), 4f)
        }
    }
}
