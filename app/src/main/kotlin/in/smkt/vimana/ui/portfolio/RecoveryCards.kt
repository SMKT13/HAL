package `in`.smkt.vimana.ui.portfolio

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.export.CsvExports
import `in`.smkt.vimana.ui.common.CsvExportButton
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

@Composable
internal fun RecoveryCard(
    r: LossRecovery,
    onSet: () -> Unit,
    /** False where a summary strip already shows what is left and the progress. */
    showHeadline: Boolean = true,
    /** Realised events for the CSV export; the button is hidden when empty. */
    events: List<RealisedEvent> = emptyList(),
    extra: @Composable () -> Unit = {},
    title: String = "Loss recovery",
    /** Caption beside the title; by default the date tracking started. */
    trailing: String? = r.startDate?.let { "since $it" },
    /** Rows shown first, also before a lifetime loss is set (Today puts this month's cap here). */
    top: @Composable () -> Unit = {},
) {
    SectionCard(title, trailing = trailing) {
        top()
        if (r.startingLoss.value == 0L && r.remainingRealised.value == 0L) {
            Note("Enter your lifetime loss so far and Vimana will track every rupee you recover until it reaches zero.")
            Button(onClick = onSet, shape = MaterialTheme.shapes.medium) { Text("Set lifetime loss") }
            return@SectionCard
        }
        if (showHeadline) RecoveryHeadline(r)
        StatGrid(buildList {
            if (r.startingLoss.value > 0) add { m -> StatTile("Starting loss", rs(r.startingLoss), m) }
            add { m -> StatTile("Recovered so far", IndianFormat.rupees(r.recoveredSoFar, showPaise = false, signed = true), m) }
            add { m -> StatTile("If open trades closed now", r.remainingIncludingOpen?.let { if (it.value == 0L) "Zero left" else "${rs(it)} left" }, m) }
            r.averageMonthly?.let { a -> add { m -> StatTile("Average per month", IndianFormat.rupees(a, showPaise = false, signed = true), m) } }
            add { m -> StatTile("Peak lifetime drawdown", rs(r.peakDrawdown), m) }
            add { m -> StatTile("Net lifetime P&L (incl. open)", r.lifetimeNet?.let { IndianFormat.rupees(it, showPaise = false, signed = true) }, m) }
        })
        StartBreakdownNote(r)
        Note("Peak drawdown: largest fall of cumulative realised P&L from its high point (starting at ₹0), in date order.")
        PaceNotes(r)
        if (r.monthly.isNotEmpty()) MonthlyBars(r.monthly)
        extra()
        CardAction(onClick = onSet) { Text(if (r.startingLoss.value > 0) "Update lifetime loss" else "Set lifetime loss") }
        if (events.isNotEmpty()) {
            CsvExportButton("Export recovery entries (CSV)", "vimana-recovery-${LocalDate.now()}.csv") {
                CsvExports.recovery(events)
            }
        }
    }
}

@Composable
private fun RecoveryHeadline(r: LossRecovery) {
    val colors = LocalVimanaColors.current
    if (r.goalReached) {
        Pill("Goal reached: lifetime loss is zero", colors.gain, colors.gainSoft)
    } else {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text("Still to recover", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(rs(r.remainingRealised) ?: "", style = MaterialTheme.typography.headlineSmall.merge(NumberStyle), color = colors.loss)
        }
    }
    r.progress?.let { pr ->
        LinearProgressIndicator(
            progress = { pr.toFloat() }, modifier = Modifier.fillMaxWidth().height(10.dp).clip(MaterialTheme.shapes.small),
            color = colors.gain, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, drawStopIndicator = {},
        )
        Text("${"%.1f".format(Locale.ROOT, pr * 100)}% recovered", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PaceNotes(r: LossRecovery) {
    r.monthsAtAverage?.let { Note("At the recent monthly average, about $it month(s) to zero. This is arithmetic on your results, not a forecast.") }
    val avg = r.averageMonthly
    if (avg != null && avg.value <= 0 && !r.goalReached) Note("Recent months are not reducing the loss yet.")
}

@Composable
private fun MonthlyBars(months: List<Pair<YearMonth, Paise>>) {
    val colors = LocalVimanaColors.current
    val max = months.maxOf { kotlin.math.abs(it.second.value) }.coerceAtLeast(1)
    val fmt = java.time.format.DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Realised by month", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        months.forEach { (ym, v) ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(ym.format(fmt), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(36.dp))
                Box(Modifier.weight(1f).height(10.dp)) {
                    Box(Modifier.fillMaxWidth(kotlin.math.abs(v.value).toFloat() / max).height(10.dp)
                        .background(if (v.value >= 0) colors.gain else colors.loss, MaterialTheme.shapes.extraSmall))
                }
                Text(IndianFormat.rupees(v, showPaise = false, signed = true), style = MaterialTheme.typography.labelMedium.merge(NumberStyle),
                    color = pnlColor(v), modifier = Modifier.width(96.dp), textAlign = TextAlign.End)
            }
        }
    }
}

/** How the starting loss is made up when trades were recorded before the carried-forward date (review finding 1). */
@Composable
private fun StartBreakdownNote(r: LossRecovery) {
    val start = r.startDate ?: return
    if (r.beforeStart.value == 0L) return
    val traded = IndianFormat.rupees(-r.beforeStart, showPaise = false, signed = r.carriedForward.value >= 0)
    if (r.carriedForward.value >= 0) Note("Starting loss = carried-forward ${rs(r.carriedForward)} plus $traded from trades recorded before $start.")
    else Note("Starting loss = $traded lost on trades recorded before $start, less ${rs(-r.carriedForward)} made on everything else.")
}
