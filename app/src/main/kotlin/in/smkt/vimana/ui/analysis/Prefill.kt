package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.ui.common.PillTabs
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.portfolio.TransactionDialog
import `in`.smkt.vimana.ui.portfolio.draftFields
import `in`.smkt.vimana.ui.portfolio.draftOf
import java.time.LocalDate

/** A trade to prefill, with the title and the current price shown in the dialog. */
internal data class Prefill(val title: String, val draft: TransactionDraft, val ltp: Paise?)

/** Keeps a picked leg while its form is open, so the form survives the app lock and a restart of the screen. */
internal val PrefillSaver = listSaver<Prefill?, Any?>(
    save = { p -> if (p == null) emptyList() else listOf(p.title, p.ltp?.value) + draftFields(p.draft) },
    restore = { l -> if (l.isEmpty()) null else Prefill(l[0] as String, draftOf(l.drop(2)), (l[1] as Long?)?.let(::Paise)) },
)

/** Expiry chips: one per stored chain, nearest first. */
@Composable
internal fun ExpiryChips(expiries: List<LocalDate>, selected: LocalDate?, onPick: (LocalDate) -> Unit) {
    if (expiries.size < 2) return
    val names = listOf("Near", "Next", "Far")
    // Desk segmented control: one part per stored expiry, nearest first.
    PillTabs(expiries, selected ?: expiries.first(), { e ->
        names.getOrNull(expiries.indexOf(e))?.let { "$it · " }.orEmpty() + e.format(EXPIRY)
    }, onPick)
}

/** Near, next and far futures with their prices and a Track position button. */
@Composable
internal fun FuturesCards(quotes: Map<String, QuoteEntity>, lotSize: Int?, onTrack: (Prefill) -> Unit) {
    val today = LocalDate.now(IST)
    val futs = quotes.values.mapNotNull { q ->
        val parts = q.instrumentKey.split(':')
        val exp = parts.getOrNull(2)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val isHalFuture = parts.getOrNull(0) == MarketKeys.UNDERLYING && parts.getOrNull(1) == "FUTURE"
        if (isHalFuture && exp?.isBefore(today) == false) exp to q else null
    }.sortedBy { it.first }.take(MAX_FUTURES)
    if (futs.isEmpty()) return
    val names = listOf("Near", "Next", "Far")
    Text("Futures", style = MaterialTheme.typography.labelLarge)
    futs.forEachIndexed { i, (exp, q) ->
        val ltp = Paise(q.lastPaise)
        val chg = q.previousClosePaise?.takeIf { it != 0L }?.let { (q.lastPaise - it) * PCT / it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${names.getOrNull(i) ?: ""} · ${exp.format(EXPIRY)}", style = MaterialTheme.typography.bodyMedium)
                Text(listOfNotNull(IndianFormat.price(ltp), chg?.let { IndianFormat.percent(it) },
                    q.openInterest?.let { "OI ${IndianFormat.compact(it)}" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = {
                onTrack(Prefill("Track HAL future ${exp.format(EXPIRY)}", draft("FUT", exp, null, lotSize), ltp))
            }) { Text("Track position") }
        }
    }
}

/** Full chain for one expiry: calls left, strike centre (ATM highlighted), puts right. Tap a row to prefill a CE or PE leg. */
/** The Track dialog for a prefill. */
@Composable
internal fun PrefillDialog(p: Prefill, onDismiss: () -> Unit, onSave: (TransactionDraft) -> List<String>) {
    TransactionDialog(onDismiss = onDismiss, onSave = { d, _ -> onSave(d).also { if (it.isEmpty()) onDismiss() } }, title = p.title, initial = p.draft,
        intro = "Enter the price you traded at" + (p.ltp?.let { " (last price ${IndianFormat.price(it)})" } ?: "") +
            ". Saved as a new manual trade in Portfolio.")
}

internal fun draft(type: String, expiry: LocalDate, strike: Paise?, lot: Int?) = TransactionDraft(
    date = LocalDate.now(IST).toString(), type = type, underlying = MarketKeys.UNDERLYING, expiry = expiry.toString(),
    strike = strike?.let { it.rupees.toBigDecimal().stripTrailingZeros().toPlainString() }.orEmpty(), side = "BUY",
    quantity = lot?.toString().orEmpty(), price = "", lotSize = lot?.toString().orEmpty(),
)


internal val EXPIRY = java.time.format.DateTimeFormatter.ofPattern("d MMM")
private const val MAX_FUTURES = 3
private const val PCT = 100.0
