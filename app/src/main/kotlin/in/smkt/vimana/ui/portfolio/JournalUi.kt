package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.journal.Journal
import `in`.smkt.vimana.core.journal.MonthJournal
import `in`.smkt.vimana.core.journal.TradeTag
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedRow
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/**
 * Journal: booked P&L by day on a month calendar, what each mistake tag cost, and the closed trades
 * of the chosen day with their tags. Built from the realised ledger only; tags never change P&L.
 */
@Composable
internal fun JournalSection(rows: List<RealisedRow>, tags: Map<Long, Set<TradeTag>>, today: LocalDate, onTag: (Long, TradeTag, Boolean) -> Unit) {
    var monthText by rememberSaveable { mutableStateOf((Journal.months(rows).firstOrNull() ?: YearMonth.from(today)).toString()) }
    val month = YearMonth.parse(monthText)
    var dayText by rememberSaveable { mutableStateOf<String?>(null) }
    val day = dayText?.let(LocalDate::parse)?.takeIf { YearMonth.from(it) == month }
    val m = Journal.month(rows, month)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CalendarCard(m, day, onMonth = { monthText = it.toString(); dayText = null }, onDay = { d ->
            dayText = if (d == day) null else d.toString()
        })
        CostCard(rows.filter { YearMonth.from(it.date) == month }, tags)
        TradesCard(rows.filter { if (day != null) it.date == day else YearMonth.from(it.date) == month }, day, month, tags, onTag)
    }
}

@Composable
private fun CalendarCard(m: MonthJournal, selected: LocalDate?, onMonth: (YearMonth) -> Unit, onDay: (LocalDate) -> Unit) {
    SectionCard("P&L calendar") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardAction(onClick = { onMonth(m.month.minusMonths(1)) }) { Text("‹ Prev") }
            Text(m.month.format(MONTH), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            CardAction(onClick = { onMonth(m.month.plusMonths(1)) }) { Text("Next ›") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Month net", IndianFormat.rupees(m.net, showPaise = false, signed = true), Modifier.weight(1f))
            StatTile("Win days", if (m.days.isEmpty()) null else "${m.winDays} of ${m.days.size}", Modifier.weight(1f))
            StatTile("Charges", IndianFormat.rupees(m.charges, showPaise = false), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth()) {
            DayOfWeek.entries.forEach {
                Text(it.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        val first = m.month.atDay(1)
        val lead = first.dayOfWeek.value - 1
        val cells: List<LocalDate?> = List(lead) { null } + (1..m.month.lengthOfMonth()).map { m.month.atDay(it) }
        val maxAbs = m.days.values.maxOfOrNull { abs(it.net.value) }?.coerceAtLeast(1L) ?: 1L
        cells.chunked(WEEK).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until WEEK) {
                    val d = week.getOrNull(i)
                    Box(Modifier.weight(1f)) { if (d != null) DayCell(d, m.days[d]?.net, maxAbs, d == selected, onDay) }
                }
            }
        }
        Text("Booked P&L per day, net of charges. A stronger colour means a bigger day. Tap a day for its trades. " +
            "Manual P&L entries, such as a carried-forward loss, are not trades and are not shown.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DayCell(d: LocalDate, net: Paise?, maxAbs: Long, selected: Boolean, onDay: (LocalDate) -> Unit) {
    val colors = LocalVimanaColors.current
    val share = net?.let { (abs(it.value).toFloat() / maxAbs).coerceIn(0f, 1f) } ?: 0f
    val bg = when {
        net == null || net.value == 0L -> MaterialTheme.colorScheme.surfaceContainerHigh
        net.value > 0 -> colors.gain.copy(alpha = MIN_ALPHA + (MAX_ALPHA - MIN_ALPHA) * share)
        else -> colors.loss.copy(alpha = MIN_ALPHA + (MAX_ALPHA - MIN_ALPHA) * share)
    }
    val label = d.format(DAY) + ": " + (net?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: "no closed trades")
    Column(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.small).background(bg)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, MaterialTheme.shapes.small) else Modifier)
            .clickable(enabled = net != null, role = Role.Button) { onDay(d) }
            .semantics(mergeDescendants = true) { contentDescription = label; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("${d.dayOfMonth}", style = MaterialTheme.typography.labelSmall,
            color = if (net == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        net?.let { Text(compact(it), style = MaterialTheme.typography.labelSmall.merge(NumberStyle), fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
}

/** "+1.2k", "−24k", "+350": short enough for a calendar cell. */
internal fun compact(p: Paise): String {
    val r = p.value / PAISE
    val sign = if (r < 0) "−" else "+"
    val a = abs(r)
    return sign + when {
        a >= LAKH -> "%.1fL".format(Locale.ROOT, a / LAKH.toDouble())
        a >= THOUSAND -> "%.1fk".format(Locale.ROOT, a / THOUSAND.toDouble()).replace(".0k", "k")
        else -> "$a"
    }
}

@Composable
internal fun CostCard(rows: List<RealisedRow>, tags: Map<Long, Set<TradeTag>>, period: String = "this month") {
    val cost = Journal.costByTag(rows, tags)
    SectionCard("What cost you most", trailing = period) {
        if (cost.isEmpty()) {
            Text("Tag your closed trades to see which habits cost the most.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        cost.forEachIndexed { i, c ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LabelValue(
                label = { Text(c.tag.label, style = MaterialTheme.typography.bodyMedium) },
                value = {
                    Text(IndianFormat.rupees(c.net, showPaise = false, signed = true) + " · ${c.trades}×",
                        style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = pnlColor(c.net))
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
            )
        }
        Text("Net of the trades with each tag. A trade with two tags counts in both.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TradesCard(rows: List<RealisedRow>, day: LocalDate?, month: YearMonth, tags: Map<Long, Set<TradeTag>>, onTag: (Long, TradeTag, Boolean) -> Unit) {
    SectionCard(if (day != null) "Trades on ${day.format(DAY)}" else "Closed trades", trailing = if (day == null) month.format(MONTH) else null) {
        if (rows.isEmpty()) {
            Text("No closed trades in this month.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        rows.take(MAX_ROWS).forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Column(Modifier.weight(1f)) {
                    Text(r.instrumentLabel, style = MaterialTheme.typography.titleSmall)
                    Text("${r.date.format(DAY)} · ${r.kind.label} · ${r.qty} qty", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(IndianFormat.rupees(r.net, showPaise = false, signed = true), style = MaterialTheme.typography.titleSmall.merge(NumberStyle),
                    color = pnlColor(r.net))
            }
            if (r.closeTxnId != 0L) TagRow(r.closeTxnId, tags[r.closeTxnId].orEmpty(), onTag)
        }
        if (rows.size > MAX_ROWS) Text("Showing the latest $MAX_ROWS. Tap a day to see its trades.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A trade's tags as quiet chips; "Tag" opens the full set to pick from. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagRow(txnId: Long, on: Set<TradeTag>, onTag: (Long, TradeTag, Boolean) -> Unit) {
    var editing by rememberSaveable(txnId) { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
        val shown = if (editing) TradeTag.entries else TradeTag.entries.filter { it in on }
        shown.forEach { t -> FilterChip(selected = t in on, onClick = { onTag(txnId, t, t !in on) }, label = { Text(t.label) }) }
        CardAction(onClick = { editing = !editing }) { Text(if (editing) "Done" else if (on.isEmpty()) "Tag this trade" else "Edit tags") }
    }
}

private const val WEEK = 7
private const val MAX_ROWS = 30
private const val MIN_ALPHA = 0.25f
private const val MAX_ALPHA = 0.85f
private const val PAISE = 100L
private const val THOUSAND = 1_000L
private const val LAKH = 100_000L
