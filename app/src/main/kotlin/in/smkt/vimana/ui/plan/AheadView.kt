package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.AheadDay
import `in`.smkt.vimana.core.planning.AheadEvent
import `in`.smkt.vimana.core.planning.AheadKind
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Ahead view: what would be left at any price, how far HAL moved before, and the dates that matter. */
@Composable
internal fun AheadView(a: AheadState?) {
    if (a == null) {
        VimanaCard {
            Text("Nothing ahead to show yet. This view needs an open HAL future or option and a HAL price.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WhatIfCard(a)
        RangeCard(a)
        DatesCard(a)
    }
}

@Composable
private fun WhatIfCard(a: AheadState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val colors = LocalVimanaColors.current
    var chosen by rememberSaveable { mutableStateOf<Float?>(null) }
    val rupees = (chosen ?: tens(a.price.rupees)).coerceIn(a.sliderPrices)
    val price = Paise.ofRupees(rupees.toDouble())
    val result = a.book.resultAt(price, a.last)
    VimanaCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("If HAL is at ${level(price)} on ${a.last.format(DAY)}", style = MaterialTheme.typography.labelMedium, color = muted)
                Text(leftWords(result), style = MaterialTheme.typography.headlineLarge.merge(NumberStyle), fontWeight = FontWeight.Bold,
                    color = if (result.isNegative) MaterialTheme.colorScheme.onSurface else colors.gain)
            }
            Slider(value = rupees, onValueChange = { chosen = tens(it.toDouble()) }, valueRange = a.sliderPrices,
                modifier = Modifier.semantics { contentDescription = "HAL price"; stateDescription = level(price) })
            Text("HAL is at ${level(a.price)} now. Before closing charges.", style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

/** "₹40,000 left" while the whole result is below zero, else how far above it. */
internal fun leftWords(result: Paise): String =
    if (result.isNegative) "${IndianFormat.rupees(-result, showPaise = false)} left" else "Zero, plus ${IndianFormat.rupees(result, showPaise = false)}"

@Composable
private fun RangeCard(a: AheadState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SectionCard("How far HAL moved before") {
        if (a.days.isEmpty()) {
            Text("Needs about a year of daily HAL prices. They load with a refresh.", style = MaterialTheme.typography.bodyMedium, color = muted)
            return@SectionCard
        }
        a.days.forEachIndexed { i, d ->
            if (i > 0) HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
            Text("By ${d.date.format(DAY)}, ${d.sessions} trading ${if (d.sessions == 1) "day" else "days"}", style = MaterialTheme.typography.titleSmall)
            rangeRows(d, a.exit, a.price).forEach { (label, value) -> ValueRow(label, value) }
        }
        Text(rangeNote(a), style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

internal fun rangeRows(d: AheadDay, exit: Paise?, price: Paise): List<Pair<String, String>> = listOfNotNull(
    "Middle 8 of 10 outcomes" to "${whole(d.low)} to ${whole(d.high)}",
    d.belowExitPct?.let { "Ended below your exit, ${level(exit!!)}" to "$it%" },
    d.zeroPct?.let { "Back to zero, ${whole(d.zeroPrice!!)} or ${if (d.zeroPrice!! >= price) "above" else "below"}" to "$it%" },
)

internal fun rangeNote(a: AheadState): String = listOfNotNull(
    "What happened over the same number of trading days since ${a.since?.format(MONTH)}, placed on today's price. It is not a forecast, and the " +
        "stretches overlap, so they are fewer separate cases than they seem.",
    "It assumes you hold everything until then and ignores your exit rule. A bought option that ends earlier counts as ended worthless, " +
        "and a later one without its time value.",
    if (a.unsettled) "An expired contract still waiting to be settled is left out." else null,
).joinToString(" ")

@Composable
private fun DatesCard(a: AheadState) {
    SectionCard("Dates that matter") {
        a.events.forEach { e -> eventWords(e).let { (what, how) -> ValueRow("${e.date.format(DAY)}: $what", how) } }
        val kinds = a.events.map { it.kind }
        val note = listOfNotNull(
            "The Budget is usually on 1 February, so check the announcement.".takeIf { AheadKind.BUDGET in kinds },
            "Results can come before their legal deadline shown here.".takeIf { AheadKind.RESULTS_DUE in kinds },
        ).joinToString(" ")
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What happens, and how sure the date is. */
internal fun eventWords(e: AheadEvent): Pair<String, String> = when (e.kind) {
    AheadKind.BUDGET -> "Union Budget" to "Usual date"
    AheadKind.RESULTS_DUE -> "HAL results" to "At the latest"
    AheadKind.FUTURES_END -> (if (e.types.size > 1) "your contracts end" else "your futures end") to "Fixed"
    AheadKind.OPTIONS_END -> when (e.types) {
        setOf(InstrumentType.PUT) -> "your puts end"
        setOf(InstrumentType.CALL) -> "your calls end"
        else -> "your options end"
    } to "Fixed"
}

private fun whole(p: Paise) = IndianFormat.group(Math.round(p.rupees))
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
