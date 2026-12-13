package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.data.IST
import java.time.LocalDate

/**
 * Rollover: closes the whole position and opens the same quantity and direction in a later expiry, saved
 * together. [expiries] are the HAL expiries with a quote; only later ones are offered.
 */
@Composable
internal fun RolloverDialog(p: Position, expiries: List<LocalDate>, onDismiss: () -> Unit, onSave: (RolloverInput) -> List<String>) {
    val later = expiries.filter { e -> p.instrument.expiry?.let { e.isAfter(it) } == true }
    var next by rememberSaveable { mutableStateOf(later.firstOrNull()?.toString()) }
    var closePx by rememberSaveable { mutableStateOf("") }
    var openPx by rememberSaveable { mutableStateOf("") }
    var closeCh by rememberSaveable { mutableStateOf("0") }
    var openCh by rememberSaveable { mutableStateOf("0") }
    var errors by rememberSaveable { mutableStateOf(listOf<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Roll over ${p.instrument.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Closes all ${kotlin.math.abs(p.netQty)} qty at your exit price and opens the same quantity " +
                    "(${if (p.isLong) "long" else "short"}) in the new expiry. Both trades are saved together and audited.",
                    style = MaterialTheme.typography.bodySmall)
                if (later.isEmpty()) Text("No later expiry is quoted yet. Refresh on Analysis first.", color = MaterialTheme.colorScheme.error)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    later.forEach { e -> FilterChip(next == e.toString(), { next = e.toString() }, label = { Text(e.toString()) }) }
                }
                Field("Exit price (old expiry)", closePx) { closePx = it }
                Field("Entry price (new expiry)", openPx) { openPx = it }
                Field("Charges on exit (₹)", closeCh) { closeCh = it }
                Field("Charges on entry (₹)", openCh) { openCh = it }
                errors.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = later.isNotEmpty(), onClick = {
                errors = onSave(RolloverInput(LocalDate.now(IST).toString(), next?.let(LocalDate::parse), closePx, openPx, closeCh, openCh))
                if (errors.isEmpty()) onDismiss()
            }) { Text("Roll over") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, { v -> onChange(v.filter { it.isDigit() || it == '.' }) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

/** What the owner typed in the rollover dialog. */
internal data class RolloverInput(
    val date: String, val nextExpiry: LocalDate?, val closePrice: String, val openPrice: String, val closeCharges: String, val openCharges: String,
)
