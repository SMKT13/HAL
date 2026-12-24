package `in`.smkt.vimana.ui.settings

import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import `in`.smkt.vimana.data.upstox.RefreshWorker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.BuildConfigInfo
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.core.backup.BackupCrypto
import `in`.smkt.vimana.data.backup.BackupRepository
import `in`.smkt.vimana.data.settings.AppSettings
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun SettingsScreen(factory: ViewModelProvider.Factory) {
    val vm: SettingsViewModel = viewModel(factory = factory)
    val s by vm.settings.collectAsStateWithLifecycle()
    val planVm: `in`.smkt.vimana.ui.plan.PlanViewModel = viewModel(factory = factory)
    val portfolioVm: `in`.smkt.vimana.ui.portfolio.PortfolioViewModel = viewModel(factory = factory)
    val portfolio by portfolioVm.state.collectAsStateWithLifecycle()
    val snackbar = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    androidx.compose.runtime.LaunchedEffect(portfolioVm) { for (m in portfolioVm.messages) snackbar.showSnackbar(m) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Data sources", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { UpstoxSection(vm, s) }
        item { GeminiSection(vm, s) }
        item { RulesSection(s, vm, planVm, portfolioVm) }
        item { PrivacySection(vm, s) }
        item { AppLockSection(s.appLock, vm::setAppLock) }
        item { AlertsSection(vm, s) }
        item { BackupSection(vm) }
        // Sample rows moved here from Portfolio (1.12.0); the card shows only while there are some.
        (portfolio as? `in`.smkt.vimana.ui.Loadable.Ready)?.value?.let { p ->
            item { `in`.smkt.vimana.ui.portfolio.SamplesCard(p, portfolioVm::clearSamples) }
        }
        item {
            SectionCard("Appearance") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.theme == ThemeMode.LIGHT, { vm.setTheme(ThemeMode.LIGHT) }, label = { Text("Light") })
                    FilterChip(s.theme == ThemeMode.DARK, { vm.setTheme(ThemeMode.DARK) }, label = { Text("Dark") })
                    FilterChip(s.theme == ThemeMode.AMOLED, { vm.setTheme(ThemeMode.AMOLED) }, label = { Text("AMOLED black") })
                }
                ToggleRow(
                    "Show extra tools",
                    "The Ideas tab with its daily briefings and AI briefing, Today's idea, and Market's peers, financials and " +
                        "shareholding. Off keeps the app on your trend rule and loss recovery. Ideas are still scored in the " +
                        "background, and nothing is deleted.",
                    s.showExtras, vm::setShowExtras,
                )
            }
        }
        item {
            SectionCard("About") {
                Text("Vimana ${BuildConfigInfo.versionName(LocalContext.current)}", style = MaterialTheme.typography.bodyMedium)
                Text("Analytical and decision-support only. Vimana never places orders.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
    }
}

@Composable
internal fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun UpstoxSection(vm: SettingsViewModel, s: AppSettings) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.upstoxMessage.collectAsStateWithLifecycle()
    // Plain remember: a pasted secret must not be written into saved instance state (audit M2).
    var token by remember { androidx.compose.runtime.mutableStateOf("") }
    val fmt = remember { java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.of("Asia/Kolkata")) }
    SectionCard("Upstox market data") {
        Text(
            "Uses a read-only Upstox Analytics token for quotes, charts, option chain, fundamentals and news. " +
                "It cannot place orders or read your Upstox holdings. The token is encrypted with the Android Keystore and never leaves this device except to Upstox.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!s.upstoxConnected) {
            OutlinedTextField(
                value = token, onValueChange = { token = it.trim() },
                label = { Text("Analytics token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { vm.connectUpstox(token); token = "" }, enabled = !busy && token.length >= 20) {
                Text("Save and test")
            }
        } else {
            Text("Connected", style = MaterialTheme.typography.bodyMedium, color = LocalVimanaColors.current.gain)
            Text(
                "Last refresh: " + (s.lastRefreshMillis?.let { fmt.format(Instant.ofEpochMilli(it)) + " IST" } ?: "never"),
                style = MaterialTheme.typography.bodySmall,
            )
            s.lastRefreshError?.let {
                Text("Issues: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Text(RefreshWorker.scheduleText + " If Upstox fails, delayed prices and daily history come from NSE's official data service and are labelled \"NSE (delayed)\".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::refresh, enabled = !busy) { Text("Refresh now") }
                OutlinedButton(onClick = vm::disconnectUpstox, enabled = !busy) { Text("Remove token") }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun PrivacySection(vm: SettingsViewModel, s: AppSettings) {
    val newsMessage by vm.newsMessage.collectAsStateWithLifecycle()
    SectionCard("AI and privacy") {
        ToggleRow("Use Gemini for answers",
            if (s.geminiConnected) "Off: Ask Vimana answers only from local calculations." else "Add a Gemini key above to enable.",
            s.externalAiEnabled, vm::setExternalAi, enabled = s.geminiConnected)
        ToggleRow(
            "Share portfolio with Gemini",
            "Allows positions, P&L and trades to be sent to Google Gemini when you ask about them. Off by default.",
            s.aiPortfolioConsent, vm::setPortfolioConsent, enabled = s.externalAiEnabled,
        )
        ToggleRow(
            "Sort HAL news with Gemini",
            "Labels each headline and alerts you only to the important ones. Sends headlines only, never your portfolio. " +
                "Uses Gemini Decision 2, a Google preview. Off by default.",
            s.newsSorting, vm::setNewsSorting, enabled = s.externalAiEnabled,
        )
        newsMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        ToggleRow("Keep conversation history", "Stored encrypted on this device only.", s.keepChatHistory, vm::setKeepHistory)
    }
}

@Composable
private fun GeminiSection(vm: SettingsViewModel, s: AppSettings) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.geminiMessage.collectAsStateWithLifecycle()
    var key by remember { androidx.compose.runtime.mutableStateOf("") } // not saved state: it is a secret
    var model by androidx.compose.runtime.saveable.rememberSaveable(s.geminiModel) { androidx.compose.runtime.mutableStateOf(s.geminiModel) }
    SectionCard("Gemini (optional)") {
        Text("Used by Ask Vimana, HAL news sorting and the AI briefing on Ideas, and only when you turn it on below. The key is encrypted with the Android Keystore. " +
            "Your portfolio is never sent unless you allow it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!s.geminiConnected) {
            OutlinedTextField(
                value = key, onValueChange = { key = it.trim() }, label = { Text("Gemini API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model, onValueChange = { model = it.trim() }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { vm.connectGemini(key, model); key = "" }, enabled = !busy && key.length >= 20) { Text("Save and test") }
        } else {
            Text("Connected · model ${s.geminiModel}", style = MaterialTheme.typography.bodyMedium, color = LocalVimanaColors.current.gain)
            OutlinedTextField(
                value = model, onValueChange = { model = it.trim() }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.setGeminiModel(model) }, enabled = !busy && model.isNotBlank() && model != s.geminiModel) { Text("Change model") }
                OutlinedButton(onClick = vm::disconnectGemini, enabled = !busy) { Text("Remove key") }
            }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun BackupSection(vm: SettingsViewModel) {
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
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.of("Asia/Kolkata"))
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text("Replace your data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Backup from ${fmt.format(Instant.ofEpochMilli(p.createdAtMillis))} IST (Vimana ${p.appVersion}):")
                    p.counts.forEach { (t, n) -> Text("• ${BackupRepository.LABELS[t] ?: t}: $n", style = MaterialTheme.typography.bodySmall) }
                    Text("Your current records will be replaced by these. This is logged in the audit trail. Create a backup of the current data first if you may need it.",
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
                    if (b.isNotEmpty() && a != b) Text("Passwords do not match", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(a) }, enabled = ok) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AlertsSection(vm: SettingsViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> vm.setPhoneAlerts(granted) }
    SectionCard("Alerts and widget") {
        ToggleRow(
            "Phone notifications",
            "Stop-loss, T1 and T2 alerts for open trade plans, your price alerts and trend signals. All alerts also appear under Notifications.",
            s.phoneAlerts,
            { on ->
                val needsPermission = Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                if (on && needsPermission) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) else vm.setPhoneAlerts(on)
            },
        )
        ToggleRow(
            "Show my P&L on the home screen widget",
            "Adds today's P&L and loss left to the Vimana widget. Anyone who sees your home screen can read them. Off by default.",
            s.widgetShowsMine,
            { vm.setWidgetShowsMine(it) },
        )
    }
}
