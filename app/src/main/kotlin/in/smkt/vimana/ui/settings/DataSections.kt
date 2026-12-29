package `in`.smkt.vimana.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.data.upstox.RefreshWorker
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@Composable
internal fun UpstoxSection(vm: SettingsViewModel, s: AppSettings) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.upstoxMessage.collectAsStateWithLifecycle()
    // Plain remember: a pasted secret must not be written into saved instance state (audit M2).
    var token by remember { androidx.compose.runtime.mutableStateOf("") }
    val fmt = remember { java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata")) }
    SectionCard("Upstox market data") {
        Text(
            "Uses a read-only Upstox Analytics token for quotes, charts, option chain, fundamentals and news. " +
                "It cannot place orders or read your Upstox holdings. " +
                "The token is encrypted with the Android Keystore and never leaves this device except to Upstox.",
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
            Text(RefreshWorker.scheduleText + " If Upstox fails, delayed prices and " +
                "daily history come from NSE's official data service and are labelled \"NSE (delayed)\".",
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
internal fun GeminiSection(vm: SettingsViewModel, s: AppSettings) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.geminiMessage.collectAsStateWithLifecycle()
    var key by remember { androidx.compose.runtime.mutableStateOf("") } // not saved state: it is a secret
    var model by androidx.compose.runtime.saveable.rememberSaveable(s.geminiModel) { androidx.compose.runtime.mutableStateOf(s.geminiModel) }
    SectionCard("Gemini (optional)") {
        Text("Used by Ask Vimana, HAL news sorting and the AI briefing on Ideas, and only when you turn it on below. " +
            "The key is encrypted with the Android Keystore. " +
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
internal fun PrivacySection(vm: SettingsViewModel, s: AppSettings) {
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
