package `in`.smkt.vimana.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.data.PhoneAlerts
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.common.AlertBlockNotice
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.alertBlock
import `in`.smkt.vimana.ui.settings.SettingsViewModel

/** The pages one tap under Settings. */
enum class SettingsPage(val route: String, val title: String) {
    COST("settings/cost", "Cost method"),
    UPSTOX("settings/upstox", "Upstox market data"),
    AI("settings/ai", "Gemini and privacy"),
    BACKUP("settings/backup", "Backup and restore"),
    ALERTS("settings/alerts", "Alerts and widget"),
    LOCK("settings/lock", "App lock"),
    LOOK("settings/look", "Appearance"),
    EXTRAS("settings/extras", "Extra tools"),
}

/** One of the pages under Settings. [vm] is the app's own, so a check, download or backup carries on when you go back to the list. */
@Composable
fun SettingsPageScreen(vm: SettingsViewModel, page: SettingsPage) {
    val s by vm.settings.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (page) {
            SettingsPage.COST -> item { CostMethodSection(vm, s) }
            SettingsPage.UPSTOX -> item { UpstoxSection(vm, s) }
            SettingsPage.AI -> { item { GeminiSection(vm, s) }; item { PrivacySection(vm, s) } }
            SettingsPage.BACKUP -> item { BackupSection(vm) }
            SettingsPage.ALERTS -> item { AlertsSection(vm, s) }
            SettingsPage.LOCK -> item { AppLockSection(s.appLock, vm::setAppLock) }
            SettingsPage.LOOK -> item { AppearanceSection(vm, s) }
            SettingsPage.EXTRAS -> item { ExtraToolsSection(vm, s) }
        }
    }
}

internal fun themeName(t: ThemeMode) = when (t) { ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark"; ThemeMode.AMOLED -> "AMOLED black" }
internal fun costName(m: CostMethod) = when (m) { CostMethod.FIFO -> "FIFO"; CostMethod.WEIGHTED_AVERAGE -> "Weighted average" }

@Composable
private fun AppearanceSection(vm: SettingsViewModel, s: AppSettings) = SectionCard("Appearance") {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { t -> FilterChip(s.theme == t, { vm.setTheme(t) }, label = { Text(themeName(t)) }) }
    }
}

@Composable
private fun ExtraToolsSection(vm: SettingsViewModel, s: AppSettings) = SectionCard("Extra tools") {
    ToggleRow(
        "Show extra tools",
        "The Ideas tab with its daily briefings and AI briefing, Today's idea, and Market's peers, financials and " +
            "shareholding. Off keeps the app on your trend rule and loss recovery. Ideas are still scored in the " +
            "background, and nothing is deleted.",
        s.showExtras, vm::setShowExtras,
    )
}

@Composable
private fun CostMethodSection(vm: SettingsViewModel, s: AppSettings) = SectionCard("Cost method for realised P&L") {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CostMethod.entries.forEach { m -> FilterChip(s.costMethod == m, { vm.setCostMethod(m) }, label = { Text(costName(m)) }) }
    }
    Text("Changing the method recalculates reports; stored transactions are never modified.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun AlertsSection(vm: SettingsViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.setPhoneAlerts(true) } // Refused: the switch stays on and the notice below says Android blocks the alerts.
    SectionCard("Alerts and widget") {
        ToggleRow(
            "Phone notifications",
            "Stop-loss, T1 and T2 alerts for open trade plans, your price alerts, your exit on a closing price and trend signals. " +
                "All alerts also appear under Notifications.",
            s.phoneAlerts,
            { on ->
                if (on && !PhoneAlerts.permitted(ctx)) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) else vm.setPhoneAlerts(on)
            },
        )
        alertBlock(s.phoneAlerts)?.let { AlertBlockNotice(it) }
        ToggleRow(
            "Show my P&L on the home screen widget",
            "Adds today's P&L and loss left to the Vimana widget. Anyone who sees your home screen can read them. Off by default.",
            s.widgetShowsMine,
            { vm.setWidgetShowsMine(it) },
        )
    }
}
