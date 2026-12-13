package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.market.OptionChain
import `in`.smkt.vimana.core.market.OptionChainRow
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.portfolio.TransactionDialog
import java.time.LocalDate
import java.util.Locale

/** A trade to prefill, with the title and the current price shown in the dialog. */
internal data class Prefill(val title: String, val draft: TransactionDraft, val ltp: Paise?)

/** Expiry chips: one per stored chain, nearest first. */
@Composable
internal fun ExpiryChips(expiries: List<LocalDate>, selected: LocalDate?, onPick: (LocalDate) -> Unit) {
    if (expiries.size < 2) return
    val names = listOf("Near", "Next", "Far")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        expiries.forEachIndexed { i, e ->
            val name = names.getOrNull(i)?.let { "$it · " }.orEmpty()
            FilterChip(e == selected, { onPick(e) }, label = { Text("$name${e.format(EXPIRY)}") })
        }
    }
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
                Text(listOfNotNull(IndianFormat.price(ltp), chg?.let { `in`.smkt.vimana.core.money.IndianFormat.percent(it) },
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
@Composable
internal fun ChainTable(chain: OptionChain, onPick: (Prefill) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { show = !show }) { Text(if (show) "Hide option chain" else "Show option chain (tap a strike to track)") }
    if (!show) return
    var picked by remember { mutableStateOf<OptionChainRow?>(null) }
    val atm = chain.rows.minByOrNull { kotlin.math.abs(it.strike.value - chain.underlyingPrice.value) }?.strike
    val scroll = rememberScrollState()
    Column(Modifier.horizontalScroll(scroll)) {
        ChainRow(HEADERS, header = true)
        chain.rows.forEach { r ->
            HorizontalDivider()
            val cells = listOf(
                r.callOi?.let(IndianFormat::compact), r.callOiChange?.let { signedCompact(it) }, r.callIv?.let(::iv), r.callLtp?.let(IndianFormat::price),
                IndianFormat.price(r.strike),
                r.putLtp?.let(IndianFormat::price), r.putIv?.let(::iv), r.putOiChange?.let { signedCompact(it) }, r.putOi?.let(IndianFormat::compact),
            ).map { it ?: "–" }
            ChainRow(cells, atm = r.strike == atm, onClick = { picked = r },
                description = "Strike ${IndianFormat.price(r.strike)}${if (r.strike == atm) ", at the money" else ""}")
        }
    }
    Text("Chain as of ${TIME_FMT.format(chain.stamp.asOf.atZone(IST))} · ${chain.stamp.source}. Lot ${chain.lotSize}.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    picked?.let { r ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Track ${IndianFormat.price(r.strike)} ${chain.expiry.format(EXPIRY)}") },
            text = { Text("Pick the leg. You enter your traded price on the next screen.") },
            confirmButton = {
                TextButton(onClick = {
                    picked = null
                    onPick(Prefill("Track ${IndianFormat.price(r.strike)} CE", draft("CE", chain.expiry, r.strike, chain.lotSize), r.callLtp))
                }) { Text("Call (CE)") }
            },
            dismissButton = {
                TextButton(onClick = {
                    picked = null
                    onPick(Prefill("Track ${IndianFormat.price(r.strike)} PE", draft("PE", chain.expiry, r.strike, chain.lotSize), r.putLtp))
                }) { Text("Put (PE)") }
            },
        )
    }
}

@Composable
private fun ChainRow(cells: List<String>, header: Boolean = false, atm: Boolean = false, onClick: (() -> Unit)? = null, description: String? = null) {
    val base = Modifier.padding(vertical = 3.dp)
    val m = base
        .then(if (atm) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Track a leg at this strike", onClick = onClick) else Modifier)
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
    Row(m) {
        cells.forEachIndexed { i, c ->
            Text(c, Modifier.width(CELL.dp), textAlign = TextAlign.Center,
                style = if (header) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                fontWeight = if (i == STRIKE_COL) FontWeight.SemiBold else null,
                color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** The Track dialog for a prefill. */
@Composable
internal fun PrefillDialog(p: Prefill, onDismiss: () -> Unit, onSave: (TransactionDraft) -> List<String>) {
    TransactionDialog(onDismiss = onDismiss, onSave = { d, _ -> onSave(d).also { if (it.isEmpty()) onDismiss() } }, title = p.title, initial = p.draft,
        intro = "Enter the price you traded at" + (p.ltp?.let { " (last price ${IndianFormat.price(it)})" } ?: "") +
            ". Saved as a new manual trade in Portfolio.")
}

private fun draft(type: String, expiry: LocalDate, strike: Paise?, lot: Int?) = TransactionDraft(
    date = LocalDate.now(IST).toString(), type = type, underlying = MarketKeys.UNDERLYING, expiry = expiry.toString(),
    strike = strike?.let { it.rupees.toBigDecimal().stripTrailingZeros().toPlainString() }.orEmpty(), side = "BUY",
    quantity = lot?.toString().orEmpty(), price = "", lotSize = lot?.toString().orEmpty(),
)

private fun iv(x: Double) = String.format(Locale.ROOT, "%.1f", x * PCT)
private fun signedCompact(x: Long) = (if (x > 0) "+" else "") + IndianFormat.compact(x)

private val HEADERS = listOf("Call OI", "Chg", "IV", "LTP", "Strike", "LTP", "IV", "Chg", "Put OI")
private val EXPIRY = java.time.format.DateTimeFormatter.ofPattern("d MMM")
private val TIME_FMT = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm")
private const val STRIKE_COL = 4
private const val CELL = 64
private const val MAX_FUTURES = 3
private const val PCT = 100.0
