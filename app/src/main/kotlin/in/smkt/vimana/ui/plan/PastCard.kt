package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.journal.ResultGroup
import `in`.smkt.vimana.core.journal.ResultStory
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRow
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Where the rows of [PastCard] lead. */
internal class PastNav(val onYears: () -> Unit, val onTrades: () -> Unit)

/** What was won back since the lowest point, then what worked, what hurt and what the puts came to. */
@Composable
private fun PastCard(s: ResultStory, nav: PastNav) {
    val colors = LocalVimanaColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val head = pastHead(s)
    VimanaCard {
        Column(Modifier.padding(16.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(head.title, style = MaterialTheme.typography.labelMedium, color = muted)
            Text(signed(head.amount), style = MaterialTheme.typography.headlineLarge.merge(NumberStyle), fontWeight = FontWeight.Bold,
                color = pnlColor(head.amount))
            Text(head.detail, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        pastRows(s).forEach { r ->
            HorizontalDivider(color = colors.cardBorder)
            LinkRow(Link(r.title, r.detail, signed(r.amount), pnlColor(r.amount), onClick = if (r.puts) nav.onTrades else nav.onYears))
        }
        HorizontalDivider(color = colors.cardBorder)
        Text(pastNote(s), style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(16.dp))
    }
}

/** The Past view: [PastCard], or a line saying nothing is booked yet. */
@Composable
internal fun PastView(s: ResultStory?, nav: PastNav) {
    if (s != null) return PastCard(s, nav)
    VimanaCard {
        Text("Nothing booked yet. Once you close a trade or import your history, your result over time shows here.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
    }
}

internal data class PastHead(val title: String, val amount: Paise, val detail: String)

internal fun pastHead(s: ResultStory): PastHead {
    val low = s.lowest
    val won = s.wonBack
    return when {
        low == null || won == null -> PastHead("Booked so far", s.points.last().total, "Your booked result has never been below zero.")
        won.value == 0L -> PastHead("Your lowest point so far", low.total, "Reached on ${low.date.format(DAY_YEAR)}.")
        else -> PastHead("Won back since ${low.date.format(DAY_YEAR)}", won, "That is ${s.wonBackPercent}% of the ${rupees(-low.total)} you were down.")
    }
}

internal data class PastRow(val title: String, val detail: String, val amount: Paise, val puts: Boolean = false)

internal fun pastRows(s: ResultStory): List<PastRow> = listOfNotNull(
    s.best?.let { PastRow("What worked", words(it), it.net) },
    s.worst?.let { PastRow("What hurt", words(it), it.net) },
    s.puts?.let { PastRow(if (it.net.value > 0) "What your puts made" else "What your puts cost", words(it), it.net, puts = true) },
)

internal fun pastNote(s: ResultStory): String = "Booked results after charges. Years run from April to March." +
    (s.enteredAsOne?.let { " ${signed(it.total)} from your lifetime loss entry, not from single trades, counts on ${it.date.format(DAY_YEAR)}." } ?: "")

private fun words(g: ResultGroup): String {
    val kind = when (g.type) {
        InstrumentType.FUTURE -> "Futures"
        InstrumentType.CALL -> "Calls"
        InstrumentType.PUT -> "Puts"
        InstrumentType.EQUITY -> "Shares"
    }
    val trades = if (g.trades == 1) "1 trade" else "${g.trades} trades"
    return g.year?.let { "$kind in ${it.label}, $trades" } ?: "$trades, all years"
}

private fun rupees(p: Paise) = IndianFormat.rupees(p, showPaise = false)
private fun signed(p: Paise) = IndianFormat.rupees(p, showPaise = false, signed = true)
private val DAY_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
