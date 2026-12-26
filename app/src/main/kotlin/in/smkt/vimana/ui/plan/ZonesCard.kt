package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

@Composable
internal fun ZonesCard(r: PlanningReport) {
    val colors = LocalVimanaColors.current
    SectionCard("Price zones", trailing = "HAL spot") {
        r.zonesUnavailable?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.stale) }
        r.zones.forEach { z ->
            VimanaCard {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(z.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).semantics { heading() })
                        if (z.current) Pill("Price is here", colors.gain, colors.gainSoft)
                    }
                    Text(z.scenario, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (r.zones.isNotEmpty()) Text(
            "Levels are from stored daily candles; the high is the highest stored, not necessarily all-time. Scenarios restate your rules.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

