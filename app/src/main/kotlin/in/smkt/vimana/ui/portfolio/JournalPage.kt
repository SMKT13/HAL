package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import `in`.smkt.vimana.core.journal.FinancialYear
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.LoadingSkeleton

/** The pages one tap under Journal. Trade plans are on their own page under Position. */
enum class JournalPage(val route: String, val title: String) {
    YEARS("journal/years", "Year by year"),
    DAYS("journal/days", "Day calendar"),
    COST("journal/cost", "What cost you most"),
    OPEN_PNL("journal/open-pnl", "Open profit, last 30 days"),
    TRADES("journal/trades", "Every trade"),
}

/** What the "Every trade" page can start. */
internal class TradeListActions(
    val onYear: (FinancialYear) -> Unit,
    val onShow: () -> Unit,
    val onVoid: (TransactionEntity) -> Unit,
    val onEdit: (TransactionEntity) -> Unit,
    val onAdjust: () -> Unit,
)

/** One of the pages under Journal, with the forms its cards can open. */
@Composable
fun JournalPageScreen(factory: ViewModelProvider.Factory, page: JournalPage) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val latestImport by vm.latestImport.collectAsStateWithLifecycle()
    val p = (state as? Loadable.Ready)?.value
    // Open forms are kept by id, so they come back after the app lock closes and opens (LockGate).
    val tradeId = { t: TransactionEntity -> t.id.toString() }
    var voiding by rememberOpenForm(p?.transactions, tradeId)
    var editing by rememberOpenForm(p?.transactions, tradeId)
    var adjusting by rememberSaveable { mutableStateOf(false) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var showTrades by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { for (m in vm.messages) snackbar.showSnackbar(m) }
    Box(Modifier.fillMaxSize()) {
        if (p == null) LoadingSkeleton() else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (page) {
                    JournalPage.YEARS -> yearByYear(p.realised)
                    JournalPage.DAYS -> item { JournalSection(p.realised, tags, p.today, vm::setTag) }
                    JournalPage.COST -> item { CostCard(p.realised, tags, "all closed trades") }
                    JournalPage.OPEN_PNL -> item { MtmSparklineCard(p.mtmHistory) }
                    JournalPage.TRADES -> {
                        latestImport?.let { i -> item { UndoImportCard(i, vm::undoImport) } }
                        everyTrade(p, year?.let(::FinancialYear), showTrades, TradeListActions(
                            onYear = { year = it.start }, onShow = { showTrades = !showTrades }, onVoid = { voiding = it },
                            onEdit = { editing = it }, onAdjust = { adjusting = true }))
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
