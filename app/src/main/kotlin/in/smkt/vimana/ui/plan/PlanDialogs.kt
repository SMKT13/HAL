package `in`.smkt.vimana.ui.plan

import `in`.smkt.vimana.ui.portfolio.Num

import `in`.smkt.vimana.data.IST
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.data.settings.MAX_RULES_CHARS
import `in`.smkt.vimana.ui.common.ErrorText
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

internal const val EXIT_TITLE = "Exit on a closing price"

private fun levelOf(text: String): Paise? = runCatching { Paise.of(text) }.getOrNull()?.takeIf { it.value > 0 }

/** The closing price to exit below, and optionally the close that moves it up and where to. Saving with no exit is not offered; "Turn off" is. */
@Composable
internal fun ClosingLevelsDialog(current: ClosingLevels?, onDismiss: () -> Unit, onSave: (Paise?, Paise?, Paise?) -> Unit) {
    fun text(p: Paise?) = p?.let { level(it).replace(",", "") }.orEmpty()
    var exit by rememberSaveable { mutableStateOf(text(current?.exitBelow)) }
    var step by rememberSaveable { mutableStateOf(text(current?.stepUpAbove)) }
    var then by rememberSaveable { mutableStateOf(text(current?.exitAfterStepUp)) }
    val unreadable = listOf(exit, step, then).any { it.isNotBlank() && levelOf(it) == null }
    val problem = if (unreadable) "Enter prices as numbers." else
        ClosingLevels(levelOf(exit), levelOf(step), levelOf(then), LocalDate.EPOCH).problem()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(EXIT_TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Vimana checks HAL's share price once a day, after the close. Prices during the day don't count.")
                Num("Exit if HAL closes below ₹", exit, Modifier.fillMaxWidth()) { exit = it }
                Text("Optional: move the exit up after a strong close.")
                Num("After a close above ₹", step, Modifier.fillMaxWidth()) { step = it }
                Num("Exit below this instead ₹", then, Modifier.fillMaxWidth()) { then = it }
                if (problem != null && exit.isNotBlank()) ErrorText(problem)
                Text("The futures have stopped trading by then, so you would act the next trading morning, at that day's price.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { onSave(levelOf(exit), levelOf(step), levelOf(then)) }, enabled = problem == null) { Text("Save") } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null, null, null) }) { Text("Turn off") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
internal fun RulesDialog(current: String?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your rules") },
        text = {
            OutlinedTextField(text, { text = it.take(MAX_RULES_CHARS) }, label = { Text("One rule per line") }, minLines = 5, maxLines = 12,
                modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { Button(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
