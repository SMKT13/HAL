package `in`.smkt.vimana.ui.signals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.analysis.EventOutcome
import `in`.smkt.vimana.core.analysis.EventStudy
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val PAST_DAYS_TITLE = "What followed similar days"

/**
 * Background for today's idea from HAL's own past: heavy-volume days and closes above the prior 52-week high, and what
 * the price did 10 or 20 sessions later. Flags the last stored day when it is one of them. Display only, not a rule.
 */
@Composable
internal fun PastDaysCard(e: EventStudy?) {
    e ?: return
    SectionCard(PAST_DAYS_TITLE, trailing = "to ${e.asOf.format(D)}") {
        val ratio = e.lastVolumeRatio?.let { "%.1f×".format(Locale.ROOT, it) } ?: "—"
        Kind(
            "Heavy volume",
            "Volume over ${EventStudy.SPIKE_RATIO}× its 50-day average. Last day: $ratio.",
            e.spikes, today = e.lastIsSpike,
        )
        Kind(
            "New 52-week high",
            "Close above the highest price of the previous year." +
                when (e.lastIsBreakout) { true -> " Last day: yes."; false -> " Last day: no."; null -> "" },
            e.breakouts, today = e.lastIsBreakout == true,
        )
        Text(
            "From HAL's stored daily prices. Small samples from one stock's past, and many come from the same runs, so " +
                "treat them as background, not a signal. Ideas stay paper-only.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Kind(title: String, rule: String, o: EventOutcome, today: Boolean) {
    val v = LocalVimanaColors.current
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (today) Pill("Last day", v.info, v.info.copy(alpha = PILL_ALPHA))
        }
        Text(rule, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val avg = o.avgPct
        val up = o.higherPct
        Text(
            if (avg == null || up == null) {
                "No such days with ${o.sessionsAhead} sessions after them yet."
            } else {
                val days = if (o.count == 1) "1 day" else "${o.count} days"
                "$days. ${o.sessionsAhead} sessions later HAL was higher ${"%.0f".format(Locale.ROOT, up)}% of the time, " +
                    "by ${signed(avg)} on average." + (o.dates.lastOrNull()?.let { " Latest: ${it.format(D)}." } ?: "")
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun signed(x: Double) = (if (x > 0) "+" else "") + "%.1f%%".format(Locale.ROOT, x).replace("-", IndianFormat.MINUS)

private val D: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private const val PILL_ALPHA = 0.16f
