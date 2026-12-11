package `in`.smkt.vimana.ui.settings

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.BuildConfigInfo
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.SettingsViewModel
import `in`.smkt.vimana.ui.common.SectionCard

@Composable
fun SettingsScreen(factory: ViewModelProvider.Factory) {
    val vm: SettingsViewModel = viewModel(factory = factory)
    val s by vm.settings.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { UpstoxSection(vm, s) }
        item { GeminiSection(vm, s) }
        item {
            SectionCard("Appearance") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.theme == ThemeMode.DARK, { vm.setTheme(ThemeMode.DARK) }, label = { Text("Dark") })
                    FilterChip(s.theme == ThemeMode.AMOLED, { vm.setTheme(ThemeMode.AMOLED) }, label = { Text("AMOLED black") })
                }
            }
        }
        item {
            SectionCard("Accounting") {
                Text("Cost method for realised P&L", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.costMethod == CostMethod.FIFO, { vm.setCostMethod(CostMethod.FIFO) }, label = { Text("FIFO") })
                    FilterChip(s.costMethod == CostMethod.WEIGHTED_AVERAGE, { vm.setCostMethod(CostMethod.WEIGHTED_AVERAGE) }, label = { Text("Weighted average") })
                }
                Text("Changing the method recalculates reports; stored transactions are never modified.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SectionCard("AI and privacy") {
                ToggleRow("Use Gemini for answers",
                    if (s.geminiConnected) "Off: Ask Vimana answers only from local calculations." else "Add a Gemini key above to enable.",
                    s.externalAiEnabled, vm::setExternalAi, enabled = s.geminiConnected)
                ToggleRow(
                    "Share portfolio with Gemini",
                    "Allows positions, P&L and trades to be sent to Google Gemini when you ask about them. Off by default.",
                    s.aiPortfolioConsent, vm::setPortfolioConsent, enabled = s.externalAiEnabled,
                )
                ToggleRow("Keep conversation history", "Stored encrypted on this device only.", s.keepChatHistory, vm::setKeepHistory)
            }
        }
        item {
            SectionCard("About") {
                Text("Vimana ${BuildConfigInfo.versionName(androidx.compose.ui.platform.LocalContext.current)}", style = MaterialTheme.typography.bodyMedium)
                Text("Analytical and decision-support only. Vimana never places orders.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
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
private fun UpstoxSection(vm: SettingsViewModel, s: `in`.smkt.vimana.data.settings.AppSettings) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.upstoxMessage.collectAsStateWithLifecycle()
    var token by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    val fmt = remember { java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(java.time.ZoneId.of("Asia/Kolkata")) }
    SectionCard("Upstox market data") {
        Text(
            "Uses a read-only Upstox Analytics token for quotes, charts, option chain, fundamentals and news. " +
                "It cannot place orders or read your Upstox holdings. The token is encrypted with the Android Keystore and never leaves this device except to Upstox.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!s.upstoxConnected) {
            androidx.compose.material3.OutlinedTextField(
                value = token, onValueChange = { token = it.trim() },
                label = { Text("Analytics token") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            androidx.compose.material3.Button(onClick = { vm.connectUpstox(token); token = "" }, enabled = !busy && token.length >= 20) {
                Text("Save and test")
            }
        } else {
            Text("Connected", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "Last refresh: " + (s.lastRefreshMillis?.let { fmt.format(java.time.Instant.ofEpochMilli(it)) + " IST" } ?: "never"),
                style = MaterialTheme.typography.bodySmall,
            )
            s.lastRefreshError?.let {
                Text("Issues: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Text("Refreshes automatically every 15 minutes on weekdays, 9:00 to 15:45 IST.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = vm::refresh, enabled = !busy) { Text("Refresh now") }
                androidx.compose.material3.OutlinedButton(onClick = vm::disconnectUpstox, enabled = !busy) { Text("Remove token") }
            }
        }
        if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun GeminiSection(vm: SettingsViewModel, s: `in`.smkt.vimana.data.settings.AppSettings) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.geminiMessage.collectAsStateWithLifecycle()
    var key by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    var model by androidx.compose.runtime.saveable.rememberSaveable(s.geminiModel) { androidx.compose.runtime.mutableStateOf(s.geminiModel) }
    SectionCard("Gemini (optional)") {
        Text("Used only by Ask Vimana, and only when you turn it on below. The key is encrypted with the Android Keystore. " +
            "Your portfolio is never sent unless you allow it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!s.geminiConnected) {
            androidx.compose.material3.OutlinedTextField(
                value = key, onValueChange = { key = it.trim() }, label = { Text("Gemini API key") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            androidx.compose.material3.OutlinedTextField(
                value = model, onValueChange = { model = it.trim() }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            androidx.compose.material3.Button(onClick = { vm.connectGemini(key, model); key = "" }, enabled = !busy && key.length >= 20) { Text("Save and test") }
        } else {
            Text("Connected · model ${s.geminiModel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            androidx.compose.material3.OutlinedTextField(
                value = model, onValueChange = { model = it.trim() }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = { vm.setGeminiModel(model) }, enabled = !busy && model.isNotBlank() && model != s.geminiModel) { Text("Change model") }
                androidx.compose.material3.OutlinedButton(onClick = vm::disconnectGemini, enabled = !busy) { Text("Remove key") }
            }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
