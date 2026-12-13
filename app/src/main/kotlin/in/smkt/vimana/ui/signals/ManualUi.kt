package `in`.smkt.vimana.ui.signals

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.ManualIdea
import `in`.smkt.vimana.core.signals.ManualIdeas
import `in`.smkt.vimana.core.signals.Validity
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.common.SectionCard
import java.time.LocalDate

/** Your own ideas for the tracker: typed in, or imported from CSV. [contract] is the nearest HAL future. */
internal class ManualUi(val contract: Instrument?, val onAdd: (ManualIdea) -> Unit, val onImport: (String) -> Unit)

@Composable
internal fun ManualCard(ui: ManualUi) {
    var open by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) context.contentResolver.openInputStream(uri)?.use { ui.onImport(it.readBytes().decodeToString()) }
    }
    SectionCard("Your own ideas", trailing = "source: Manual") {
        Text(
            "Track ideas of your own with the same rule (fills, T1 trail to T2, charges). They are kept apart from Pre, Live, Post and AI. " +
                "Scoring needs stored one-minute candles of that contract. CSV columns: ${ManualIdeas.HEADER.joinToString(", ")}; " +
                "instrument FUT, CE or PE; dates YYYY-MM-DD; validity INTRADAY or NEXT_SESSION.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ open = true }, enabled = ui.contract != null) { Text("Add idea") }
            OutlinedButton({ picker.launch(arrayOf("text/*", "text/csv", "text/comma-separated-values")) }) { Text("Import CSV") }
        }
        if (ui.contract == null) Text("Refresh on the Analysis tab first, so the HAL future is known.", style = MaterialTheme.typography.bodySmall)
    }
    val c = ui.contract
    if (open && c != null) ManualDialog(c, { ui.onAdd(it); open = false }) { open = false }
}

@Composable
private fun ManualDialog(contract: Instrument, onSave: (ManualIdea) -> Unit, onDismiss: () -> Unit) {
    var type by rememberSaveable { mutableStateOf(InstrumentType.FUTURE) }
    var validity by rememberSaveable { mutableStateOf(Validity.INTRADAY) }
    val f = rememberFields()
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add your idea") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${contract.label}. For CE and PE the levels are on the future's price (CE = expect up, PE = expect down); you buy the option.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(InstrumentType.FUTURE to "Future (long)", InstrumentType.CALL to "Buy CE", InstrumentType.PUT to "Buy PE").forEach { (t, l) ->
                        FilterChip(type == t, { type = t }, label = { Text(l) })
                    }
                }
                if (type != InstrumentType.FUTURE) Field("Strike", f.strike)
                Field("Entry from", f.low); Field("Entry to", f.high); Field("Stop", f.stop); Field("Target 1", f.t1); Field("Target 2", f.t2)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Validity.entries.forEach { v -> FilterChip(validity == v, { validity = v }, label = { Text(v.label) }) }
                }
                OutlinedTextField(f.note.value, { f.note.value = it.take(NOTE_MAX) }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton({
                runCatching {
                    ManualIdea(LocalDate.now(IST), type, contract.expiry!!, if (type == InstrumentType.FUTURE) null else Paise.of(f.strike.value),
                        Paise.of(f.low.value), Paise.of(f.high.value), Paise.of(f.stop.value), Paise.of(f.t1.value), Paise.of(f.t2.value),
                        validity, f.note.value.trim())
                }.onSuccess(onSave).onFailure { error = "Enter every price as a number, for example 5012.50." }
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

private class Fields(
    val strike: androidx.compose.runtime.MutableState<String>, val low: androidx.compose.runtime.MutableState<String>,
    val high: androidx.compose.runtime.MutableState<String>, val stop: androidx.compose.runtime.MutableState<String>,
    val t1: androidx.compose.runtime.MutableState<String>, val t2: androidx.compose.runtime.MutableState<String>,
    val note: androidx.compose.runtime.MutableState<String>,
)

@Composable
private fun rememberFields() = Fields(
    rememberSaveable { mutableStateOf("") }, rememberSaveable { mutableStateOf("") }, rememberSaveable { mutableStateOf("") },
    rememberSaveable { mutableStateOf("") }, rememberSaveable { mutableStateOf("") }, rememberSaveable { mutableStateOf("") },
    rememberSaveable { mutableStateOf("") },
)

@Composable
private fun Field(label: String, s: androidx.compose.runtime.MutableState<String>) =
    OutlinedTextField(s.value, { s.value = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))

private const val NOTE_MAX = 200
