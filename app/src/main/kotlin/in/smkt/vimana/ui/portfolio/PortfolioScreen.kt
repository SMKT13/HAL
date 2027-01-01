package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.LegView
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.core.risk.Bound
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.plan.ClosingLevelsDialog
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.plan.exitText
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

/** The Position tab: the open position on one page. */
@Composable
fun PortfolioScreen(factory: ViewModelProvider.Factory, onOpenTool: (PositionTool) -> Unit = {}) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    val planVm: PlanViewModel = viewModel(factory = factory)
    val settings by planVm.settings.collectAsStateWithLifecycle()
    val report by planVm.report.collectAsStateWithLifecycle()
    var editExit by rememberSaveable { mutableStateOf(false) }
    val close = CloseExit(exitText(settings.closingLevels, (report as? Loadable.Ready)?.value?.closing, settings.phoneAlerts)) { editExit = true }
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
    var settling by rememberOpenForm(positions, positionId)
    var acting by rememberOpenForm(positions, positionId)
    var prefill by rememberSaveable(stateSaver = TitledDraftSaver) { mutableStateOf<Pair<String, TransactionDraft>?>(null) }
    var editing by rememberOpenForm(ready?.transactions, tradeId)
    var alerting by rememberOpenForm(positions, positionId)
    var rolling by rememberOpenForm(positions, positionId)
    val picker = `in`.smkt.vimana.ui.common.rememberCsvPicker(onError = { vm.say(it) }) { vm.checkImport(it) }
    val importing by vm.importing.collectAsStateWithLifecycle()
    val savingImport by vm.savingImport.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        val s = state
        val checking = importing
        if (s !is Loadable.Ready) {
            LoadingSkeleton()
        } else if (checking != null) {
            ImportPreviewPage(checking, savingImport, onChoose = vm::chooseOverlap, onCancel = vm::cancelImport) { vm.saveImport(checking, it) }
        } else {
            val p = s.value
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                openPosition(p, plans, trend, close, onOpenTool, OpenActions(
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
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (editExit) ClosingLevelsDialog(settings.closingLevels, onDismiss = { editExit = false }) { a, b, c ->
        planVm.setClosingLevels(a, b, c); editExit = false
    }
    if (adding) TransactionDialog(onDismiss = { adding = false }, onSave = { d, _ -> vm.add(d).also { if (it.isEmpty()) adding = false } })
    prefill?.let { (title, draft) ->
        TransactionDialog(onDismiss = { prefill = null }, onSave = { d, _ -> vm.add(d).also { if (it.isEmpty()) prefill = null } },
            title = title, initial = draft, intro = "Enter the price you traded at. Recorded as a new trade; earlier trades are unchanged.")
    }
    editing?.let { t -> EditTradeDialog(t, onDismiss = { editing = null }) { d, r -> vm.edit(t.id, d, r).also { if (it.isEmpty()) editing = null } } }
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
    settling?.let { pos ->
        SettleDialog(pos, onDismiss = { settling = null }, onConfirm = { price, charges -> vm.settle(pos, price, charges); settling = null })
    }
    if (planning) PlanDialog(onDismiss = { planning = false }, held = planHeld, onSave = { f -> vm.createPlan(f).also { if (it.isEmpty()) planning = false } })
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
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
