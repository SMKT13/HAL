package `in`.smkt.vimana.ui.plan

import `in`.smkt.vimana.ui.portfolio.Num

import `in`.smkt.vimana.data.IST
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun CapDialog(current: Paise?, onDismiss: () -> Unit, onSave: (Paise?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.let { (it.value / 100).toString() } ?: "") }
    val parsed = runCatching { Paise.of(text) }.getOrNull()?.takeIf { it.value > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Monthly loss cap") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("When booked losses this month reach this amount, the Today tab tells you to stop trading until next month. Optional.")
                Num("Cap ₹", text, Modifier.fillMaxWidth()) { text = it }
            }
        },
        confirmButton = { Button(onClick = { onSave(parsed) }, enabled = parsed != null) { Text("Save") } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text("Turn off") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
internal fun TargetDialog(current: LocalDate?, onDismiss: () -> Unit, onSave: (LocalDate?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.let { YearMonth.from(it).toString() } ?: "") }
    val ym = runCatching { YearMonth.parse(text.trim()) }.getOrNull()?.takeIf { !it.isBefore(YearMonth.now(IST)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recovery target") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The month by which you want the loss back to zero, as YYYY-MM (for example 2027-12).")
                OutlinedTextField(text, { text = it }, label = { Text("Target month") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = text.isNotBlank() && ym == null)
            }
        },
        confirmButton = { Button(onClick = { onSave(ym?.atEndOfMonth()) }, enabled = ym != null) { Text("Save") } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text("Clear") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
