package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import `in`.smkt.vimana.ui.common.missing
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Bound
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.MoneyRow
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.portfolio.LegView
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.PlanView
import `in`.smkt.vimana.data.export.CsvExports
import `in`.smkt.vimana.ui.common.CsvExportButton
import `in`.smkt.vimana.ui.common.GradientButton
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.MISSING
import `in`.smkt.vimana.ui.common.PillTabs
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.ui.text.style.TextAlign
import java.time.YearMonth

private fun rs(p: Paise?) = p?.let { IndianFormat.rupees(it, showPaise = false) }
private fun px(p: Paise?) = p?.let { IndianFormat.price(it) }
private fun bound(b: Bound?) = when (b) {
    is Bound.Finite -> IndianFormat.rupees(b.amount, showPaise = false)
    Bound.Unbounded -> "Unlimited"
    null -> null
}

/** Sub-sections of the Portfolio tab, so it is no longer one long scroll. */
enum class PortfolioSection(val label: String) { POSITIONS("Positions"), RISK("Risk"), PLANS("Plans"), HISTORY("History") }

@Composable
fun PortfolioScreen(factory: ViewModelProvider.Factory) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    var planning by rememberSaveable { mutableStateOf(false) }
    var exiting by remember { mutableStateOf<PlanView?>(null) }
    var noting by remember { mutableStateOf<PlanView?>(null) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { for (m in vm.messages) snackbar.showSnackbar(m) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var adjusting by rememberSaveable { mutableStateOf(false) }
    var voiding by remember { mutableStateOf<TransactionEntity?>(null) }
    var settling by remember { mutableStateOf<Position?>(null) }
    var acting by remember { mutableStateOf<Position?>(null) }
    var prefill by remember { mutableStateOf<Pair<String, TransactionDraft>?>(null) }
    var editing by remember { mutableStateOf<TransactionEntity?>(null) }
    var alerting by remember { mutableStateOf<Position?>(null) }
    var rolling by remember { mutableStateOf<Position?>(null) }
    var section by rememberSaveable { mutableStateOf(PortfolioSection.POSITIONS) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) context.contentResolver.openInputStream(uri)?.use { vm.import(it.readBytes().decodeToString()) }
    }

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
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (section) {
                        PortfolioSection.POSITIONS -> {
                            item { SummaryCard(p) }
                            if (p.expiredOpen.isNotEmpty()) item { ExpiredCard(p.expiredOpen) { settling = it } }
                            item { PositionsCard(p, onOpen = { acting = it }) }
                            item { ExposureCard(p) }
                            item { MtmSparklineCard(p.mtmHistory) }
                            item { AlertsCard(p, vm::removeAlert) }
                            item { SamplesCard(p, vm::clearSamples) }
                        }
                        PortfolioSection.RISK -> {
                            if (listOf(p.hedge, p.stress, p.finder).all { it == null } && p.rollovers.isEmpty()) {
                                item { SectionCard("Risk") { Note("Hedge, stress test and rollover appear once you hold an open position.") } }
                            }
                            if (p.hedge != null) item { HedgeCard(p) }
                            if (p.finder != null) item { HedgeFinderCard(p) }
                            if (p.stress != null) item { StressCard(p) }
                            if (p.rollovers.isNotEmpty()) item { RolloverCard(p) }
                        }
                        PortfolioSection.PLANS -> {
                            item { PlansCard(plans, onNew = { planning = true }, onExit = { exiting = it }, onNote = { noting = it }) }
                            item { PerformanceCard(plans) }
                        }
                        PortfolioSection.HISTORY -> {
                            item { RealisedCard(p) }
                            item { HistoryCard(p.transactions, onVoid = { voiding = it }, onEdit = { editing = it }, onAdjust = { adjusting = true }) }
                        }
                    }
                }
            }
        }
        if (section == PortfolioSection.POSITIONS && s is Loadable.Ready) {
            Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    SmallFloatingActionButton(onClick = { menu = true },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text("⋯", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { contentDescription = "More portfolio actions" })
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Import CSV") }, onClick = {
                            menu = false; picker.launch(arrayOf("text/*", "application/vnd.ms-excel", "application/octet-stream"))
                        })
                    }
                }
                Spacer(Modifier.height(10.dp))
                GradientButton("Add trade", onClick = { adding = true }, leading = "+")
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
    val st = (state as? Loadable.Ready)?.value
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
        AlertDialog(pos.instrument.label, onDismiss = { alerting = null }) { above, price, note ->
            vm.addAlert(pos.instrument.key, above, price, note).also { if (it == null) alerting = null }
        }
    }
    val removal by vm.removal.collectAsStateWithLifecycle()
    removal?.let { plan ->
        RemovePositionDialog(plan, onDismiss = vm::cancelRemoval, onConfirm = { r, confirm -> vm.removePosition(plan, r, confirm) })
    }
    voiding?.let { t -> VoidDialog(t, onDismiss = { voiding = null }, onConfirm = { reason -> vm.void(t.id, reason); voiding = null }) }
    settling?.let { pos -> SettleDialog(pos, onDismiss = { settling = null }, onConfirm = { price -> vm.settle(pos, price); settling = null }) }
    if (planning) PlanDialog(onDismiss = { planning = false }, onSave = { f -> vm.createPlan(f).also { if (it.isEmpty()) planning = false } })
    exiting?.let { v -> ExitDialog(v, onDismiss = { exiting = null }, onSave = { d, p, q, c -> vm.recordExit(v, d, p, q, c); exiting = null }) }
    noting?.let { v -> NoteDialog(v, onDismiss = { noting = null }, onSave = { t -> vm.addNote(v.entity.id, t); noting = null }) }
    if (adjusting) AdjustmentDialog(onDismiss = { adjusting = false }, onSave = { d, a, n -> vm.addAdjustment(d, a, n); adjusting = false })
}

@Composable
private fun SummaryCard(p: PortfolioState) {
    val s = p.summary
    VimanaCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.valuations.isEmpty() && s.lifetimeRealised.value == 0L && p.transactions.isEmpty()) {
                EmptyState("No positions yet", "Add a transaction or import a CSV. All figures come from the accounting engine.")
                return@Column
            }
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text("Open P&L", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // With a missing price the total is unknown: show the priced positions only, clearly labelled.
                val shown = s.openPnl ?: s.pricedOpenPnl.takeIf { s.pricedCount > 0 }
                Text(shown?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: MISSING,
                    style = MaterialTheme.typography.headlineMedium.merge(NumberStyle), fontWeight = FontWeight.SemiBold,
                    color = if (shown == null) MaterialTheme.colorScheme.onSurfaceVariant else pnlColor(shown),
                    modifier = Modifier.missing(shown == null))
                if (s.openPnl == null && s.valuations.isNotEmpty()) {
                    val unpriced = s.valuations.size - s.pricedCount
                    Text(
                        if (s.pricedCount > 0) "On ${s.pricedCount} of ${s.valuations.size} positions · $unpriced without a price"
                        else "No prices yet for open positions",
                        style = MaterialTheme.typography.labelMedium, color = LocalVimanaColors.current.stale,
                    )
                }
                s.todayPnl?.let { t ->
                    Text("Today " + IndianFormat.rupees(t, showPaise = false, signed = true),
                        style = MaterialTheme.typography.labelLarge.merge(NumberStyle), color = pnlColor(t))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            StatGrid(buildList {
                add { m -> StatTile("Invested premium", rs(s.investedPremium), m) }
                add { m -> StatTile("Lifetime realised", s.lifetimeRealised.let { IndianFormat.rupees(it, showPaise = false, signed = true) }, m) }
                add { m -> StatTile("Lifetime net", s.lifetimeNet?.let { IndianFormat.rupees(it, showPaise = false, signed = true) }, m) }
                p.hedge?.let { h ->
                    add { m -> StatTile("Hedge coverage", h.coveragePct?.let { "%.0f%%".format(it) } ?: "No exposure", m) }
                    add { m -> StatTile("Max expiry loss", bound(h.maxExpiryLoss), m) }
                }
            })
            if (s.unpricedInstruments.isNotEmpty()) Note("Lifetime net and hedge values need every price; they show — until prices arrive.")
            if (s.issues.isNotEmpty()) Note("Ledger warnings: " + s.issues.joinToString("; ") { "#${it.txnId}: ${it.message}" })
        }
    }
}

@Composable
private fun PositionsCard(p: PortfolioState, onOpen: (Position) -> Unit) {
    SectionCard("Positions", trailing = p.summary.valuations.size.takeIf { it > 0 }?.let { "$it open" }) {
        if (p.summary.valuations.isEmpty()) { Note("No open positions."); return@SectionCard }
        Note("Tap a position to add, close, edit or remove.")
        val colors = LocalVimanaColors.current
        p.summary.valuations.forEachIndexed { i, v ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val pos = v.position
            val lots = kotlin.math.abs(pos.netQty).toDouble() / pos.instrument.lotSize
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .clickable(onClickLabel = "Manage position") { onOpen(pos) }
                .padding(vertical = 6.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(if (pos.isLong) "Long" else "Short", if (pos.isLong) colors.gain else colors.loss, if (pos.isLong) colors.gainSoft else colors.lossSoft)
                        Text(pos.instrument.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    }
                    Text(
                        "${kotlin.math.abs(pos.netQty)} qty · ${"%.2f".format(lots).trimEnd('0').trimEnd('.')} ${if (lots == 1.0) "lot" else "lots"}" +
                            " · avg ${"%,.2f".format(pos.avgPriceRupees ?: 0.0)}",
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LegLine(p, pos.instrument.key)
                    if (pos.openCharges.value != 0L) {
                        Text("Charges ${rs(pos.openCharges)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(v.unrealisedGross?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: "Unpriced",
                        style = MaterialTheme.typography.titleSmall.merge(NumberStyle),
                        color = if (v.unrealisedGross == null) colors.stale else pnlColor(v.unrealisedGross))
                    Text("LTP ${px(v.price) ?: "–"}", style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun RolloverCard(p: PortfolioState) {
    SectionCard("Rollover planner") {
        p.rollovers.forEach { r ->
            Text("${r.position.instrument.label}: ${r.daysToExpiry} day(s) to expiry", style = MaterialTheme.typography.bodyMedium)
            if (r.nextKey == null || r.spread == null) {
                Note("Next-month futures price unavailable, so the roll cannot be priced.")
            } else {
                ValueRow("Roll spread (next − current)", px(r.spread))
                MoneyRow("Roll cost for ${kotlin.math.abs(r.position.netQty)} qty", r.cost?.let { -it })
                Note("Excludes brokerage and charges for the two legs.")
            }
        }
    }
}

@Composable
private fun ExpiredCard(expired: List<Position>, onSettle: (Position) -> Unit) {
    SectionCard("Expired, awaiting settlement") {
        expired.forEach { pos ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${pos.netQty} × ${pos.instrument.label}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { onSettle(pos) }) { Text("Settle") }
            }
        }
        Note("Enter the final settlement price of HAL to close these at expiry value.")
    }
}

@Composable
private fun HedgeCard(p: PortfolioState) {
    val h = p.hedge!!
    SectionCard("Hedge") {
        ValueRow("Exposure (futures/equity qty)", h.exposureQty.toString())
        ValueRow("Hedged / unhedged qty", "${h.hedgedQty} / ${h.unhedgedQty}")
        ValueRow("Coverage", h.coveragePct?.let { "%.0f%%".format(it) })
        MoneyRow("Hedge premium paid", h.hedgePremium, signed = false)
        MoneyRow("Hedge value now", h.hedgeValue, signed = false)
        ValueRow("Maximum expiry loss", bound(h.maxExpiryLoss))
        ValueRow("Maximum expiry profit", bound(maxProfit(p)))
        MoneyRow("Further downside from now", h.conditionalDownside?.let { -it })
        ValueRow("Expiry break-even", if (h.breakEvens.isEmpty()) "None" else h.breakEvens.joinToString { IndianFormat.price(it) })
        if (p.recovery.isNotEmpty()) ValueRow("Lifetime recovery price", p.recovery.joinToString { IndianFormat.price(it) })
        if (h.mixedExpiries) Note("Positions have different expiries; expiry figures assume one common settlement price.")
        ExpiryPayoffChart(p)
    }
}

@Composable
private fun HedgeFinderCard(p: PortfolioState) {
    val f = p.finder!!
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard("Hedge finder") {
        if (f.alternatives.isEmpty()) { Note(f.reason ?: "No alternatives."); return@SectionCard }
        TextButton(onClick = { open = !open }) { Text(if (open) "Hide alternatives" else "Show ${f.alternatives.size} alternatives") }
        if (!open) return@SectionCard
        f.alternatives.forEach { a ->
            HorizontalDivider()
            Text("${a.label}: buy ${a.qty} ${a.instrument.label} @ ${px(a.premiumPerUnit)}", style = MaterialTheme.typography.bodyMedium)
            ValueRow("Cost", rs(a.cost))
            ValueRow("Protection starts", "${px(a.instrument.strike)} (${IndianFormat.percent(a.protectionDistancePct, 1)})")
            ValueRow("Coverage", "%.0f%%".format(a.coveragePct))
            ValueRow("Break-even", a.breakEvens.joinToString { IndianFormat.price(it) }.ifEmpty { "None" })
            ValueRow("Maximum expiry loss", bound(a.maxExpiryLoss))
            ValueRow("P&L at −20% (without → with)", "${rs(a.lossAtAdverse20Before)} → ${rs(a.lossAtAdverse20After)}")
            Note(a.tradeOff)
        }
        f.assumptions.forEach { Note("• $it") }
    }
}

@Composable
private fun StressCard(p: PortfolioState) {
    val r = p.stress!!
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard("Stress test", trailing = p.underlyingLabel?.let { "$it ${px(p.underlyingPrice)}" }) {
        TextButton(onClick = { open = !open }) { Text(if (open) "Hide scenarios" else "Show −20% to +20% scenarios") }
        if (!open) return@SectionCard
        Row(Modifier.fillMaxWidth()) {
            listOf("Move", "Price", "Expiry", "Now*", "+7 days*").forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        r.rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text("${if (row.movePct > 0) "+" else ""}${row.movePct}%", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text("%,.0f".format(row.underlying.rupees), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.merge(NumberStyle))
                listOf(row.expiryPnl, row.nowPnl, row.sevenDayPnl).forEach { v ->
                    Text(v?.let { IndianFormat.rupees(it, showPaise = false) }?.replace("₹", "") ?: "–", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = pnlColor(v))
                }
            }
        }
        Note("* Theoretical estimates, not market prices.")
        r.assumptions.forEach { Note("• $it") }
    }
}

@Composable
private fun HistoryCard(txns: List<TransactionEntity>, onVoid: (TransactionEntity) -> Unit, onEdit: (TransactionEntity) -> Unit, onAdjust: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    SectionCard("Trade history", trailing = "${txns.size} entries") {
        Row {
            TextButton(onClick = { open = !open }) { Text(if (open) "Hide" else "Show") }
            TextButton(onClick = onAdjust) { Text("Add historical P&L") }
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
                if (t.kind == "TRADE") TextButton(onClick = { onEdit(t) }) { Text("Edit") }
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
            Text("${if (pos.isLong) "Long" else "Short"} ${kotlin.math.abs(pos.netQty)} qty · avg ${"%,.2f".format(pos.avgPriceRupees ?: 0.0)}",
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
                    if (t.kind == "TRADE") TextButton(onClick = { onEdit(t) }) { Text("Edit") }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            TextButton(onClick = onRemove) { Text("Remove position (entered by mistake)", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
internal fun RecoveryCard(
    r: LossRecovery,
    onSet: () -> Unit,
    /** False where a summary strip already shows what is left and the progress. */
    showHeadline: Boolean = true,
    /** Realised events for the CSV export; the button is hidden when empty. */
    events: List<RealisedEvent> = emptyList(),
    extra: @Composable () -> Unit = {},
) {
    SectionCard("Loss recovery", trailing = r.startDate?.let { "since $it" }) {
        if (r.startingLoss.value == 0L && r.remainingRealised.value == 0L) {
            Note("Enter your lifetime loss so far and Vimana will track every rupee you recover until it reaches zero.")
            Button(onClick = onSet, shape = MaterialTheme.shapes.medium) { Text("Set lifetime loss") }
            return@SectionCard
        }
        if (showHeadline) RecoveryHeadline(r)
        StatGrid(buildList {
            if (r.startingLoss.value > 0) add { m -> StatTile("Starting loss", rs(r.startingLoss), m) }
            add { m -> StatTile("Recovered so far", IndianFormat.rupees(r.recoveredSoFar, showPaise = false, signed = true), m) }
            add { m -> StatTile("If open trades closed now", r.remainingIncludingOpen?.let { if (it.value == 0L) "Zero left" else "${rs(it)} left" }, m) }
            r.averageMonthly?.let { a -> add { m -> StatTile("Average per month", IndianFormat.rupees(a, showPaise = false, signed = true), m) } }
            add { m -> StatTile("Peak lifetime drawdown", rs(r.peakDrawdown), m) }
            add { m -> StatTile("Net lifetime P&L (incl. open)", r.lifetimeNet?.let { IndianFormat.rupees(it, showPaise = false, signed = true) }, m) }
        })
        Note("Peak drawdown: largest fall of cumulative realised P&L from its high point (starting at ₹0), in date order.")
        PaceNotes(r)
        if (r.monthly.isNotEmpty()) MonthlyBars(r.monthly)
        extra()
        TextButton(onClick = onSet) { Text(if (r.startingLoss.value > 0) "Update lifetime loss" else "Set lifetime loss") }
        if (events.isNotEmpty()) {
            CsvExportButton("Export recovery entries (CSV)", "vimana-recovery-${LocalDate.now()}.csv") {
                CsvExports.recovery(events)
            }
        }
    }
}

@Composable
private fun RecoveryHeadline(r: LossRecovery) {
    val colors = LocalVimanaColors.current
    if (r.goalReached) {
        Pill("Goal reached: lifetime loss is zero", colors.gain, colors.gainSoft)
    } else {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text("Still to recover", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(rs(r.remainingRealised) ?: "", style = MaterialTheme.typography.headlineSmall.merge(NumberStyle), color = colors.loss)
        }
    }
    r.progress?.let { pr ->
        LinearProgressIndicator(
            progress = { pr.toFloat() }, modifier = Modifier.fillMaxWidth().height(10.dp).clip(MaterialTheme.shapes.small),
            color = colors.gain, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, drawStopIndicator = {},
        )
        Text("${"%.1f".format(pr * 100)}% recovered", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PaceNotes(r: LossRecovery) {
    r.monthsAtAverage?.let { Note("At the recent monthly average, about $it month(s) to zero. This is arithmetic on your results, not a forecast.") }
    val avg = r.averageMonthly
    if (avg != null && avg.value <= 0 && !r.goalReached) Note("Recent months are not reducing the loss yet.")
}

@Composable
private fun MonthlyBars(months: List<Pair<YearMonth, Paise>>) {
    val colors = LocalVimanaColors.current
    val max = months.maxOf { kotlin.math.abs(it.second.value) }.coerceAtLeast(1)
    val fmt = java.time.format.DateTimeFormatter.ofPattern("MMM")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Realised by month", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        months.forEach { (ym, v) ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(ym.format(fmt), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(36.dp))
                Box(Modifier.weight(1f).height(10.dp)) {
                    Box(Modifier.fillMaxWidth(kotlin.math.abs(v.value).toFloat() / max).height(10.dp)
                        .background(if (v.value >= 0) colors.gain else colors.loss, MaterialTheme.shapes.extraSmall))
                }
                Text(IndianFormat.rupees(v, showPaise = false, signed = true), style = MaterialTheme.typography.labelMedium.merge(NumberStyle),
                    color = pnlColor(v), modifier = Modifier.width(96.dp), textAlign = TextAlign.End)
            }
        }
    }
}
