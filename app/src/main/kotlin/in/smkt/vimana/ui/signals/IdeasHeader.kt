package `in`.smkt.vimana.ui.signals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.BriefingWindow
import `in`.smkt.vimana.core.market.CalendarView
import `in`.smkt.vimana.core.market.DayStatus
import `in`.smkt.vimana.core.signals.PaperTest
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Top of Ideas in the desk layout: the time, the market state, the paper-only rule with how many ideas are scored so far,
 * and Update now.
 */
@Composable
internal fun IdeasHeader(
    calendar: CalendarView?, paper: PaperTest, busy: Boolean, msg: String?, onUpdate: () -> Unit,
    clock: () -> ZonedDateTime = { ZonedDateTime.now(IST) },
) {
    val colors = LocalVimanaColors.current
    val now = tickingTime(clock)
    VimanaCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(now.format(STAMP), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false))
                calendar?.let { c ->
                    val fg = when (c.status) {
                        DayStatus.OPEN -> colors.gain
                        DayStatus.PRE_OPEN -> colors.warning
                        else -> colors.neutral
                    }
                    Pill(c.status.label, fg, fg.copy(alpha = TAG_ALPHA))
                }
            }
            Text("Daily and live briefings", style = MaterialTheme.typography.titleLarge)
            Text(paperText(paper), style = MaterialTheme.typography.bodyMedium)
            Text(
                "Experimental, rule ${RuleVersion.V3_1.id}. Suggestions only: you place any order yourself. 1 lot of the nearest monthly " +
                    "future (longs only) and a bought at-the-money monthly CE or PE. Exit at the stop or Target 2; " +
                    "once Target 1 is passed it becomes the stop. Results lock when a trade ends.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = colors.cardBorder)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onUpdate, enabled = !busy) { Text(if (busy) "Updating…" else "Update now") }
                msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * "Best time for each briefing": a banner for now (window, caution or holiday), then each window with its hours, what it is
 * for and whether it is now, done, next or later today; then the on-demand live check when the market is open.
 */
@Composable
internal fun WindowsCard(ui: BriefingUi, clock: () -> ZonedDateTime = { ZonedDateTime.now(IST) }) {
    val now = tickingTime(clock)
    val v = ui.calendar ?: return
    val colors = LocalVimanaColors.current
    SectionCard("Best time for each briefing") {
        bannerOf(v)?.let { (text, color) -> Note(text, color) }
        val trading = v.status == DayStatus.OPEN || v.status == DayStatus.PRE_OPEN || v.status == DayStatus.CLOSED
        BriefingWindow.entries.forEach { w -> WindowTile(w, if (trading) stateOf(v, w, now) else null) }
        val next = v.nextWindow
        val at = v.nextWindowAt
        if (!trading && next != null && at != null) {
            Text("Next: ${next.label}, ${NEXT.format(at)}", style = MaterialTheme.typography.bodyMedium)
        }
        if (!v.holidaysKnown) {
            Text("Exchange holidays not loaded yet (refresh with your Upstox token). Weekends are known; a holiday would look like a trading day.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (v.status == DayStatus.OPEN) LiveButton(ui, v.window?.isLive == true)
    }
}

/**
 * The current time, read again every [TICK_MS]. The market calendar only changes at window edges, so without this the header
 * clock (and "Done" against the time) stayed at the minute the screen was first drawn (review 2026-12-18).
 */
@Composable
internal fun tickingTime(clock: () -> ZonedDateTime): ZonedDateTime {
    val t by produceState(clock(), clock) {
        while (true) {
            delay(TICK_MS)
            value = clock()
        }
    }
    return t
}

/** Where a window stands on a trading day: now, already over, the next one, or later. */
private fun stateOf(v: CalendarView, w: BriefingWindow, now: ZonedDateTime) = when {
    v.window == w -> WindowState.NOW
    now.toLocalTime() >= w.to -> WindowState.DONE
    v.nextWindow == w -> WindowState.NEXT
    else -> WindowState.LATER
}

@Composable
private fun LiveButton(ui: BriefingUi, inLiveWindow: Boolean) {
    Button(onClick = ui.findLive, enabled = !ui.finding, modifier = Modifier.fillMaxWidth()) {
        Text(if (ui.finding) "Looking…" else "Find a live idea")
    }
    Text(if (inLiveWindow) "Best time for live ideas." else "Outside the live windows (09:30–09:45, 13:30–14:15).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private enum class WindowState(val label: String) { NOW("Prime now"), DONE("Done"), NEXT("Next"), LATER("Later") }

/** Text and colour for the banner at the top of the windows card, or null when there is nothing to flag. */
@Composable
private fun bannerOf(v: CalendarView): Pair<String, Color>? {
    val colors = LocalVimanaColors.current
    return when {
        v.holidayName != null -> "Exchange holiday: ${v.holidayName}." to colors.neutral
        v.caution != null -> "Caution: ${v.caution!!.label}. Avoid new entries until ${HM.format(v.caution!!.to)}." to colors.warning
        v.window != null -> "${v.window!!.label} window now, until ${HM.format(v.window!!.to)}." to colors.gain
        else -> null
    }
}

@Composable
private fun Note(text: String, color: Color) {
    val shape = MaterialTheme.shapes.medium
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = color,
        modifier = Modifier.fillMaxWidth().clip(shape).background(color.copy(alpha = TINT_ALPHA))
            .border(1.dp, color.copy(alpha = BORDER_ALPHA), shape).padding(12.dp),
    )
}

@Composable
private fun WindowTile(w: BriefingWindow, state: WindowState?) {
    val colors = LocalVimanaColors.current
    val shape = MaterialTheme.shapes.medium
    val accent = when (state) {
        WindowState.NOW -> colors.gain
        WindowState.NEXT -> colors.info
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(accent?.copy(alpha = TINT_ALPHA) ?: MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, accent?.copy(alpha = BORDER_ALPHA) ?: colors.cardBorder, shape)
            .padding(12.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(w.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            state?.let { st ->
                val fg = accent ?: colors.neutral
                Pill(st.label, fg, fg.copy(alpha = TAG_ALPHA))
            }
        }
        Text("${HM.format(w.from)} – ${HM.format(w.to)} IST", style = MaterialTheme.typography.bodyMedium.merge(`in`.smkt.vimana.ui.theme.NumberStyle),
            fontWeight = FontWeight.SemiBold)
        Text(purpose(w), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What each window is for, in the owner's terms. */
private fun purpose(w: BriefingWindow) = when (w) {
    BriefingWindow.PRE_MARKET -> "Levels and today's plan from settled daily bars, before the 09:00 pre-open."
    BriefingWindow.LIVE_OPEN -> "Opening-range break with VWAP, once the opening swings have settled."
    BriefingWindow.LIVE_MIDDAY -> "A second live check after the midday chop."
    BriefingWindow.POST_MARKET -> "Closing prices and settled open interest, for ideas the next day."
}

/** Scored paper ideas the owner wants before judging the rule (SM, 2026-12-13). */
internal const val TO_JUDGE = 60

/** The paper-only rule, how far the test is, and what the average result so far can and cannot say. */
internal fun paperText(p: PaperTest): String = buildString {
    fun rs(x: `in`.smkt.vimana.core.money.Paise) = `in`.smkt.vimana.core.money.IndianFormat.rupees(x, showPaise = false, signed = true)
    append("Paper only until $TO_JUDGE morning ideas are positive after charges. ${p.days} of $TO_JUDGE counted, one per trading day.")
    val avg = p.average ?: return@buildString
    append(" Average ${rs(avg)} each after charges")
    val lo = p.averageLow; val hi = p.averageHigh
    append(when {
        lo == null || hi == null -> "; too few to say more."
        lo.value > 0 -> "; the true average is likely between ${rs(lo)} and ${rs(hi)}."
        else -> "; the true average could be anywhere from ${rs(lo)} to ${rs(hi)}, so a profit is not shown yet."
    })
}
private val STAMP = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'IST'", Locale.ENGLISH)
private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val NEXT = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH)
private const val TAG_ALPHA = 0.12f
private const val TICK_MS = 30_000L
private const val TINT_ALPHA = 0.08f
private const val BORDER_ALPHA = 0.45f
