package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.ui.common.CardAction
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.LegView
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.core.risk.Bound
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.util.Locale


internal fun rs(p: Paise?) = p?.let { IndianFormat.rupees(it, showPaise = false) }
internal fun px(p: Paise?) = p?.let { IndianFormat.price(it) }
internal fun bound(b: Bound?) = when (b) {
    is Bound.Finite -> IndianFormat.rupees(b.amount, showPaise = false)
    Bound.Unbounded -> "Unlimited"
    null -> null
}

/** The two pages of the Position tab: what is open now, and the journal of what is closed. */
enum class PortfolioSection(val label: String) { OPEN("Open position"), JOURNAL("Journal") }

@Composable
fun PortfolioScreen(factory: ViewModelProvider.Factory, onOpenTool: (PositionTool) -> Unit = {}) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    var planning by rememberSaveable { mutableStateOf(false) }
    var planHeld by rememberSaveable { mutableStateOf<String?>(null) }
    // Open forms are kept by id, so they come back after the app lock closes and opens (LockGate).
    val ready = (state as? Loadable.Ready)?.value
    val positions = ready?.let { p -> (p.summary.valuations.map { it.position } + p.expiredOpen).distinct() }
    val positionId = { p: Position -> p.instrument.key }
    val tradeId = { t: TransactionEntity -> t.id.toString() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { for (m in vm.messages) snackbar.showSnackbar(m) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var adjusting by rememberSaveable { mutableStateOf(false) }
    var voiding by rememberOpenForm(ready?.transactions, tradeId)
    var settling by rememberOpenForm(positions, positionId)
    var acting by rememberOpenForm(positions, positionId)
    var prefill by rememberSaveable(stateSaver = TitledDraftSaver) { mutableStateOf<Pair<String, TransactionDraft>?>(null) }
    var editing by rememberOpenForm(ready?.transactions, tradeId)
    var alerting by rememberOpenForm(positions, positionId)
    var rolling by rememberOpenForm(positions, positionId)
    var section by rememberSaveable { mutableStateOf(PortfolioSection.OPEN) }
    val openList = rememberLazyListState()
    val journalList = rememberLazyListState()
    val picker = `in`.smkt.vimana.ui.common.rememberCsvPicker(onError = { vm.say(it) }) { vm.import(it) }

    Box(Modifier.fillMaxSize()) {
        val s = state
        if (s !is Loadable.Ready) {
            LoadingSkeleton()
        } else {
            val p = s.value
            Column(Modifier.fillMaxSize()) {
                PillTabs(PortfolioSection.entries, section, { it.label }, { section = it },
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                LazyColumn(
                    // Each page keeps its own place, so Journal never opens part way down.
                    state = if (section == PortfolioSection.OPEN) openList else journalList,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (section) {
                        PortfolioSection.OPEN -> openPosition(p, plans, trend, onOpenTool, OpenActions(
                            onAdd = { adding = true },
                            onImport = { picker.launch(arrayOf("text/*", "application/vnd.ms-excel", "application/octet-stream")) },
                            onSettle = { settling = it }, onSetLevel = { alerting = it },
                            position = PositionActions(
                                onManage = { acting = it }, onAlert = { alerting = it }, onRoll = { rolling = it },
                                onPlan = { pos ->
                                    planHeld = "${if (pos.isLong) "long" else "short"} ${kotlin.math.abs(pos.netQty)} ${pos.instrument.label}"
                                    planning = true
                                },
                            ),
                        ))
                        PortfolioSection.JOURNAL -> {
                            item { JournalSection(p.realised, tags, p.today, vm::setTag) }
                            item { MtmSparklineCard(p.mtmHistory) }
                            // Full records (realised ledger and every trade) sit under the journal, as History did before.
                            item { RealisedCard(p) }
                            item { HistoryCard(p.transactions, onVoid = { voiding = it }, onEdit = { editing = it }, onAdjust = { adjusting = true }) }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (adding) TransactionDialog(onDismiss = { adding = false }, onSave = { d, _ -> vm.add(d).also { if (it.isEmpty()) adding = false } })
    prefill?.let { (title, draft) ->
        TransactionDialog(onDismiss = { prefill = null }, onSave = { d, _ -> vm.add(d).also { if (it.isEmpty()) prefill = null } },
            title = title, initial = draft, intro = "Enter the price you traded at. Recorded as a new trade; earlier trades are unchanged.")
    }
    editing?.let { t ->
        TransactionDialog(onDismiss = { editing = null }, onSave = { d, r -> vm.edit(t.id, d, r).also { if (it.isEmpty()) editing = null } },
            title = "Edit trade", initial = draftFor(t), reasonRequired = true,
            intro = "The original is voided and kept in history; the corrected trade replaces it in all P&L.")
    }
    val st = ready
    acting?.let { pos ->
        PositionSheet(
            pos, trades = st?.transactions?.filter { it.instrumentKey == pos.instrument.key }.orEmpty(),
            leg = st?.legs?.firstOrNull { it.position.instrument.key == pos.instrument.key },
            onAlert = { acting = null; alerting = pos },
            onRoll = { acting = null; rolling = pos }.takeIf { pos.instrument.expiry != null },
            onDismiss = { acting = null },
            onAddMore = { acting = null; prefill = "Add to position" to draftFor(pos, if (pos.isLong) "BUY" else "SELL") },
            onClose = { acting = null; prefill = "Close position" to draftFor(pos, if (pos.isLong) "SELL" else "BUY", kotlin.math.abs(pos.netQty)) },
            onEdit = { t -> acting = null; editing = t },
            onRemove = { acting = null; vm.prepareRemoval(pos.instrument.key) },
        )
    }
    rolling?.let { pos ->
        RolloverDialog(pos, st?.futureExpiries.orEmpty(), onDismiss = { rolling = null }) { vm.rollover(pos, it) }
    }
    alerting?.let { pos ->
        AlertDialog(pos.instrument.label, startAbove = !pos.isLong, onDismiss = { alerting = null }) { above, price, note ->
            vm.addAlert(pos.instrument.key, above, price, note).also { if (it == null) alerting = null }
        }
    }
    val removal by vm.removal.collectAsStateWithLifecycle()
    removal?.let { plan ->
        RemovePositionDialog(plan, onDismiss = vm::cancelRemoval, onConfirm = { r, confirm -> vm.removePosition(plan, r, confirm) })
    }
    voiding?.let { t -> VoidDialog(t, onDismiss = { voiding = null }, onConfirm = { reason -> vm.void(t.id, reason); voiding = null }) }
    settling?.let { pos ->
        SettleDialog(pos, onDismiss = { settling = null }, onConfirm = { price, charges -> vm.settle(pos, price, charges); settling = null })
    }
    if (planning) PlanDialog(onDismiss = { planning = false }, held = planHeld, onSave = { f -> vm.createPlan(f).also { if (it.isEmpty()) planning = false } })
    if (adjusting) AdjustmentDialog(onDismiss = { adjusting = false }, onSave = { d, a, n -> vm.addAdjustment(d, a, n); adjusting = false })
}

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
                    Text("${LocalDate.ofEpochDay(t.tradeEpochDay)} · charges ${rs(Paise(t.chargesPaise))} · ${t.source.lowercase()}${if (t.kind != "TRADE") " · expiry settlement" else ""}${if (t.notes.isNotBlank()) " · ${t.notes}" else ""}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (t.kind == "TRADE") CardAction(onClick = { onEdit(t) }) { Text("Edit") }
                TextButton(onClick = { onVoid(t) }) { Text("Void") }
            }
        }
        if (txns.size > 200) Note("Showing latest 200.")
    }
}

@Composable
internal fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PositionSheet(
    pos: Position, trades: List<TransactionEntity>, onDismiss: () -> Unit,
    onAddMore: () -> Unit, onClose: () -> Unit, onEdit: (TransactionEntity) -> Unit, onRemove: () -> Unit,
    leg: LegView? = null, onAlert: () -> Unit = {}, onRoll: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(pos.instrument.label, style = MaterialTheme.typography.titleLarge)
            Text("${if (pos.isLong) "Long" else "Short"} ${kotlin.math.abs(pos.netQty)} qty · avg ${"%,.2f".format(Locale.ROOT, pos.avgPriceRupees ?: 0.0)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onAddMore, modifier = Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) { Text("Add more") }
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) { Text("Close / reduce") }
            }
            leg?.let { LegDetails(it) }
            Row {
                TextButton(onClick = onAlert) { Text("Add price alert") }
                onRoll?.let { TextButton(onClick = it) { Text("Roll over to next expiry") } }
            }
            Text("Trades in this position", style = MaterialTheme.typography.titleSmall)
            trades.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${t.side} ${t.quantity} @ ${px(Paise(t.pricePaise))}", style = MaterialTheme.typography.bodyMedium.merge(NumberStyle))
                        Text("${LocalDate.ofEpochDay(t.tradeEpochDay)} · charges ${rs(Paise(t.chargesPaise))}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (t.kind == "TRADE") CardAction(onClick = { onEdit(t) }) { Text("Edit") }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            TextButton(onClick = onRemove) { Text("Remove position (entered by mistake)", color = MaterialTheme.colorScheme.error) }
        }
    }
}
