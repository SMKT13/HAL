package `in`.smkt.halatlas.ui.settings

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.halatlas.BuildConfigInfo
import `in`.smkt.halatlas.core.accounting.CostMethod
import `in`.smkt.halatlas.data.settings.ThemeMode
import `in`.smkt.halatlas.ui.SettingsViewModel
import `in`.smkt.halatlas.ui.common.SectionCard

@Composable
fun SettingsScreen(factory: ViewModelProvider.Factory) {
    val vm: SettingsViewModel = viewModel(factory = factory)
    val s by vm.settings.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                ToggleRow("Use Gemini for answers", "Off: Ask Atlas answers only from local calculations.", s.externalAiEnabled, vm::setExternalAi)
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
                Text("HAL Atlas ${BuildConfigInfo.versionName(androidx.compose.ui.platform.LocalContext.current)}", style = MaterialTheme.typography.bodyMedium)
                Text("Analytical and decision-support only. HAL Atlas never places orders.",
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
