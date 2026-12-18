package `in`.smkt.vimana.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Shown instead of the app when the encrypted database can't be opened (for example the phone lost the
 * Keystore key that unlocks it). Nothing is deleted: "Start with an empty app" renames the old files aside.
 */
@Composable
fun DatabaseProblemScreen(reason: String, onStartFresh: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Vimana can't open your data", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text("Your trades are stored encrypted with a key kept by this phone. The phone could not unlock them, " +
                "which can happen after a system reset of the key store or when data was copied from another phone.")
            Text("To carry on: start with an empty app, then go to Settings > Backup and restore your latest backup file. " +
                "The unreadable files are kept on the phone, renamed, not deleted.")
            Text("Reason: $reason", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { confirm = true }) { Text("Start with an empty app") }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Start with an empty app?") },
            text = { Text("Your current data stays unreadable and is set aside. Restore a backup from Settings afterwards to get your trades back.") },
            confirmButton = { TextButton(onClick = { confirm = false; onStartFresh() }) { Text("Start empty") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}
