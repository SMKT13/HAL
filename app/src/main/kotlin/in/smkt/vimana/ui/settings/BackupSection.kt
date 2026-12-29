package `in`.smkt.vimana.ui.settings

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.smkt.vimana.BuildConfigInfo
import `in`.smkt.vimana.core.backup.BackupCrypto
import `in`.smkt.vimana.data.backup.BackupRepository
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

@Composable
internal fun BackupSection(vm: SettingsViewModel) {
    val ctx = LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.backupMessage.collectAsStateWithLifecycle()
    val preview by vm.restorePreview.collectAsStateWithLifecycle()
    // Both are kept while the app lock is closed: choosing a file can easily take over a minute. Typed passwords are not.
    var askExport by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var restoreUri by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<Uri?>(null) }
    val version = BuildConfigInfo.versionName(ctx)

    val createDoc = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> vm.writeBackup(uri, ctx.contentResolver, version) }
    val openDoc = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> restoreUri = uri }

    SectionCard("Backup and restore") {
        Text("Backs up transactions, historical P&L, plans, journal, audit log, saved news and Ask history into one password-protected file " +
            "(AES-256). Market data is downloaded again; the Upstox token and Gemini key are never included.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { askExport = true }, enabled = !busy) { Text("Create backup") }
            OutlinedButton(onClick = { openDoc.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Restore") }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }

    if (askExport) PasswordDialog(
        title = "Backup password", confirmTwice = true, confirmLabel = "Choose file",
        onDismiss = { askExport = false },
        onConfirm = { pw ->
            askExport = false
            vm.prepareExport(pw)
            createDoc.launch("vimana-backup-${LocalDate.now()}.vbak")
        },
    )
    restoreUri?.let { uri ->
        PasswordDialog(
            title = "Backup password", confirmTwice = false, confirmLabel = "Open",
            onDismiss = { restoreUri = null },
            onConfirm = { pw -> restoreUri = null; vm.readBackup(uri, pw, ctx.contentResolver) },
        )
    }
    preview?.let { (p, _) ->
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"))
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text("Replace your data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Backup from ${fmt.format(Instant.ofEpochMilli(p.createdAtMillis))} IST (Vimana ${p.appVersion}):")
                    p.counts.forEach { (t, n) -> Text("• ${BackupRepository.LABELS[t] ?: t}: $n", style = MaterialTheme.typography.bodySmall) }
                    Text("Your current records will be replaced by these. This is logged in the audit trail. " +
                        "Create a backup of the current data first if you may need it.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmRestore) { Text("Replace") } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PasswordDialog(title: String, confirmTwice: Boolean, confirmLabel: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var a by remember { androidx.compose.runtime.mutableStateOf("") }
    var b by remember { androidx.compose.runtime.mutableStateOf("") }
    val min = BackupCrypto.MIN_PASSWORD
    val ok = a.length >= min && (!confirmTwice || a == b)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val pwField: @Composable (String, String, (String) -> Unit) -> Unit = { label, v, set ->
                    OutlinedTextField(
                        value = v, onValueChange = set, label = { Text(label) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                pwField("Password (at least $min characters)", a) { a = it }
                if (confirmTwice) {
                    pwField("Repeat password", b) { b = it }
                    if (b.isNotEmpty() && a != b) {
                        Text("Passwords do not match", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(a) }, enabled = ok) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
