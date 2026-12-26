package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import java.time.LocalDate

/** The pages one tap under Journal. Trade plans are on their own page under Position. */
enum class JournalPage(val route: String, val title: String) {
    DAYS("journal/days", "Day calendar"),
    COST("journal/cost", "What cost you most"),
    OPEN_PNL("journal/open-pnl", "Open profit, last 30 days"),
    TRADES("journal/trades", "Every trade"),
}

/** One of the pages under Journal, with the forms its cards can open. */
@Composable
fun JournalPageScreen(factory: ViewModelProvider.Factory, page: JournalPage) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val p = (state as? Loadable.Ready)?.value
    // Open forms are kept by id, so they come back after the app lock closes and opens (LockGate).
    val tradeId = { t: TransactionEntity -> t.id.toString() }
    var voiding by rememberOpenForm(p?.transactions, tradeId)
    var editing by rememberOpenForm(p?.transactions, tradeId)
    var adjusting by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { for (m in vm.messages) snackbar.showSnackbar(m) }
    Box(Modifier.fillMaxSize()) {
        if (p == null) LoadingSkeleton() else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (page) {
                    JournalPage.DAYS -> item { JournalSection(p.realised, tags, p.today, vm::setTag) }
                    JournalPage.COST -> item { CostCard(p.realised, tags, "all closed trades") }
                    JournalPage.OPEN_PNL -> item { MtmSparklineCard(p.mtmHistory) }
                    JournalPage.TRADES -> {
                        item { HistoryCard(p.transactions, onVoid = { voiding = it }, onEdit = { editing = it }, onAdjust = { adjusting = true }) }
                        item { RealisedCard(p) }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    editing?.let { t -> EditTradeDialog(t, onDismiss = { editing = null }) { d, r -> vm.edit(t.id, d, r).also { if (it.isEmpty()) editing = null } } }
    voiding?.let { t -> VoidDialog(t, onDismiss = { voiding = null }, onConfirm = { reason -> vm.void(t.id, reason); voiding = null }) }
    if (adjusting) AdjustmentDialog(onDismiss = { adjusting = false }, onSave = { d, a, n -> vm.addAdjustment(d, a, n); adjusting = false })
}

@Composable
internal fun EditTradeDialog(t: TransactionEntity, onDismiss: () -> Unit, onSave: (TransactionDraft, String) -> List<String>) =
    TransactionDialog(onDismiss = onDismiss, onSave = onSave, title = "Edit trade", initial = draftFor(t), reasonRequired = true,
        intro = "The original is voided and kept in history; the corrected trade replaces it in all P&L.")

@Composable
private fun HistoryCard(txns: List<TransactionEntity>, onVoid: (TransactionEntity) -> Unit, onEdit: (TransactionEntity) -> Unit, onAdjust: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard("Trade history", trailing = "${txns.size} entries") {
        Row {
            CardAction(onClick = { open = !open }) { Text(if (open) "Hide" else "Show") }
            CardAction(onClick = onAdjust) { Text("Add historical P&L") }
        }
        if (!open) return@SectionCard
        txns.take(200).forEach { t ->
            HorizontalDivider()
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
                if (t.kind == "TRADE") CardAction(onClick = { onEdit(t) }) { Text("Edit") }
                TextButton(onClick = { onVoid(t) }) { Text("Void") }
            }
        }
        if (txns.size > 200) Note("Showing latest 200.")
    }
}

