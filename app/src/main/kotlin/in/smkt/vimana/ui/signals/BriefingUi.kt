package `in`.smkt.vimana.ui.signals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.CalendarView
import `in`.smkt.vimana.core.signals.BriefingInputs
import `in`.smkt.vimana.core.signals.InputItem
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.isFigure
import `in`.smkt.vimana.ui.theme.NumberStyle
import `in`.smkt.vimana.ui.common.SectionCard
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class BriefingUi(val calendar: CalendarView?, val finding: Boolean, val findLive: () -> Unit)

private val DAY_HM = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH)

/** Every input the briefing used. Tap a row for its formula and time; stale or missing values are marked. */
@Composable
internal fun InputsCard(inputs: BriefingInputs?, marketOpen: Boolean, now: Instant = Instant.now()) {
    val inp = inputs ?: return
    SectionCard("Briefing inputs", trailing = "Tap for formula") {
        inp.items.forEach { InputRow(it, marketOpen, now) }
    }
}

@Composable
private fun InputRow(item: InputItem, marketOpen: Boolean, now: Instant) {
    var open by rememberSaveable(item.label) { mutableStateOf(false) }
    val stale = marketOpen && item.asOf != null && Duration.between(item.asOf, now) > STALE_QUOTE && item.label in LIVE_INPUTS
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show formula") { open = !open }) {
        LabelValue(
            label = { Text(item.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            value = {
                // Pure figures in IBM Plex Mono like the rest of the app; words and position lists stay in DM Sans.
                val figures = item.value?.let(::isFigure) == true
                Text(item.value?.let(::keepItemsTogether) ?: "Unavailable",
                    style = if (figures) MaterialTheme.typography.bodyMedium.merge(NumberStyle) else MaterialTheme.typography.bodyMedium,
                    color = if (item.value == null || stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (stale) Text("Stale: older than 15 minutes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (open) {
            Text(item.formula, style = MaterialTheme.typography.bodySmall)
            Text("As of ${item.asOf?.let { DAY_HM.format(it.atZone(IST)) } ?: "now"}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A comma list wraps only between its items, so "HAL 4400 PE 29 DEC +300" is never split across two lines. */
internal fun keepItemsTogether(v: String): String = v.split(", ").joinToString(", ") { it.replace(' ', '\u00A0') }

private val STALE_QUOTE: Duration = Duration.ofMinutes(15)
/** Inputs that come from live quotes (daily-bar indicators are not stale intraday). */
private val LIVE_INPUTS = setOf("NIFTY 50", "Defence peers", "PCR (OI)", "Max pain", "ATM IV", "Top OI", "OI change", "Futures basis")
