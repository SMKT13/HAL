package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.journal.FinancialYear
import `in`.smkt.vimana.core.journal.Journal
import `in`.smkt.vimana.core.journal.YearResult
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedRow
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.ImportBatch
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.MoneyRow
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.SectionHeader
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun yearOf(t: TransactionEntity) = FinancialYear.of(LocalDate.ofEpochDay(t.tradeEpochDay))

/**
 * Every trade and the realised ledger, one financial year at a time once there is more than one. [chosen] is the picked year;
 * until one is picked, the latest. Rows are separate list items, so a long history opens without a pause.
 */
internal fun LazyListScope.everyTrade(p: PortfolioState, chosen: FinancialYear?, open: Boolean, actions: TradeListActions) {
    val years = p.transactions.map(::yearOf).distinct().sortedDescending()
    val year = if (years.size < 2) null else chosen?.takeIf { it in years } ?: years.first()
    val shown = if (year == null) p.transactions else p.transactions.filter { yearOf(it) == year }
    if (year != null) item { YearChips(years, year, actions.onYear) }
    item {
        SectionCard("Trade history", trailing = "${shown.size} entries") {
            Row {
                CardAction(onClick = actions.onShow) { Text(if (open) "Hide" else "Show") }
                CardAction(onClick = actions.onAdjust) { Text("Add historical P&L") }
            }
        }
    }
    if (open) shown.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.tradeEpochDay)) }.forEach { (month, trades) ->
        item(key = "month $month") { SectionHeader(month.format(MONTH)) }
        items(trades, key = { it.id }) { TradeRow(it, actions) }
    }
    item { RealisedCard(p, year) }
}

@Composable
private fun YearChips(years: List<FinancialYear>, selected: FinancialYear, onYear: (FinancialYear) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        years.forEach { y -> FilterChip(selected = y == selected, onClick = { onYear(y) }, label = { Text(y.label) }) }
    }
}

@Composable
private fun TradeRow(t: TransactionEntity, actions: TradeListActions) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${t.side} ${t.quantity} ${t.instrument().label} @ ${px(Paise(t.pricePaise))}", style = MaterialTheme.typography.bodySmall)
                Text(
                    listOfNotNull(
                        "${LocalDate.ofEpochDay(t.tradeEpochDay)}", "charges ${rs(Paise(t.chargesPaise))}", t.source.lowercase(),
                        "expiry settlement".takeIf { t.kind != "TRADE" }, t.notes.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (t.kind == "TRADE") CardAction(onClick = { actions.onEdit(t) }) { Text("Edit") }
            TextButton(onClick = { actions.onVoid(t) }) { Text("Void") }
        }
        HorizontalDivider()
    }
}

/** Booked result of each financial year, newest first, with the total on top once there is more than one. */
internal fun LazyListScope.yearByYear(rows: List<RealisedRow>) {
    val years = Journal.years(rows)
    if (years.isEmpty()) {
        item { EmptyState("No closed trades yet", "When you close a position its result appears here, by financial year.") }
        return
    }
    if (years.size > 1) item {
        YearCard("All years", YearResult(years.last().year, sum(years) { it.futures }, sum(years) { it.options }, sum(years) { it.shares },
            sum(years) { it.charges }, years.sumOf { it.trades }))
    }
    items(years, key = { it.year.start }) { YearCard(it.year.label, it) }
    item {
        Note("A year runs from 1 April to 31 March. Each trade counts in the year it was closed. Your lifetime loss figure is not a trade " +
            "and is left out.")
    }
}

private fun sum(years: List<YearResult>, of: (YearResult) -> Paise) = Paise(years.sumOf { of(it).value })

@Composable
private fun YearCard(title: String, y: YearResult) = SectionCard(title, trailing = if (y.trades == 1) "1 closed trade" else "${y.trades} closed trades") {
    MoneyRow("Futures", y.futures)
    MoneyRow("Options", y.options)
    if (y.shares.value != 0L) MoneyRow("Shares", y.shares)
    MoneyRow("Charges", y.charges, signed = false)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    MoneyRow("After charges", y.net)
}

/** The latest import, with the way back. */
@Composable
internal fun UndoImportCard(i: ImportBatch, onUndo: (Long) -> Unit) {
    var asking by rememberSaveable(i.id) { mutableStateOf(false) }
    SectionCard("Latest import", trailing = "${i.trades} entries") {
        Note("Imported ${importedOn(i)}.")
        CardAction(onClick = { asking = true }) { Text("Undo this import") }
    }
    if (asking) UndoImportDialog(i, onDismiss = { asking = false }) { asking = false; onUndo(i.id) }
}

@Composable
private fun UndoImportDialog(i: ImportBatch, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Undo this import?") },
    text = {
        Text("This removes the ${i.trades} entries imported ${importedOn(i)}, with any corrections and tags you made to them. Trades of yours it " +
            "replaced come back, and so does your earlier lifetime loss figure unless you changed it since. Other trades stay as they are, so if " +
            "you closed one of these positions by hand, that closing trade is left on its own and shows as a new position until you remove it.")
    },
    confirmButton = { TextButton(onClick = onConfirm) { Text("Undo import", color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Keep it") } },
)

private fun importedOn(i: ImportBatch) = Instant.ofEpochMilli(i.id).atZone(IST).format(WHEN)

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
