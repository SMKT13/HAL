package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.KpiTile
import `in`.smkt.vimana.ui.common.KpiGrid
import `in`.smkt.vimana.ui.common.RollingText
import `in`.smkt.vimana.core.accounting.PositionValuation
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import `in`.smkt.vimana.data.PlanView
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.instrument
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.GradientButton
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.MISSING
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.missing
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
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

/** Sub-sections of the Portfolio tab, so it is no longer one long scroll. */
enum class PortfolioSection(val label: String) { POSITIONS("Positions"), RISK("Risk"), PLANS("Plans"), JOURNAL("Journal") }

@Composable
fun PortfolioScreen(factory: ViewModelProvider.Factory, onOpenPayoff: () -> Unit = {}) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    val appSettings by vm.settings.collectAsStateWithLifecycle()
    val lotSize by vm.lotSize.collectAsStateWithLifecycle()
    var sizingOpen by rememberSaveable { mutableStateOf(false) }
    var planning by rememberSaveable { mutableStateOf(false) }
    var planHeld by rememberSaveable { mutableStateOf<String?>(null) }
    // Open forms are kept by id, so they come back after the app lock closes and opens (LockGate).
    val ready = (state as? Loadable.Ready)?.value
    val positions = ready?.let { p -> (p.summary.valuations.map { it.position } + p.expiredOpen).distinct() }
    val positionId = { p: Position -> p.instrument.key }
    val planId = { v: PlanView -> v.entity.id.toString() }
    val tradeId = { t: TransactionEntity -> t.id.toString() }
    var exiting by rememberOpenForm(plans?.plans, planId)
    var noting by rememberOpenForm(plans?.plans, planId)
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
    var section by rememberSaveable { mutableStateOf(PortfolioSection.POSITIONS) }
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
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (section) {
                        PortfolioSection.POSITIONS -> {
                            item { SummaryCard(p) }
                            if (p.expiredOpen.isNotEmpty()) item { ExpiredCard(p.expiredOpen) { settling = it } }
                            item {
                                PositionsCard(p, plans?.plans.orEmpty(), PositionActions(
                                    onManage = { acting = it }, onAlert = { alerting = it }, onRoll = { rolling = it },
                                    onPlan = { pos ->
                                        planHeld = "${if (pos.isLong) "long" else "short"} ${kotlin.math.abs(pos.netQty)} ${pos.instrument.label}"
                                        planning = true
                                    },
                                ))
                            }
                            item { LegsCard(p) }
                            item { TrendCard(trend, p.netDelta, TrendView.exposure(p).second, showSizing = false) }
                        }
                        PortfolioSection.RISK -> {
                            if (listOf(p.hedge, p.stress, p.finder, p.payoff).all { it == null } && p.rollovers.isEmpty()) {
                                item { SectionCard("Risk") { Note("Hedge, stress test and rollover appear once you hold an open position.") } }
                            }
                            if (p.payoff != null) item { PayoffLinkCard(p.payoff, p.hedge?.gap, onOpenPayoff) }
                            item { ExposureCard(p) }
                            if (p.hedge != null || p.finder != null) item { HedgeCard(p) }
                            if (p.stress != null) item { StressCard(p) }
                            if (p.rollovers.isNotEmpty()) item { RolloverCard(p) }
                            item {
                                val sizing = Sizing(appSettings.tradingCapitalPaise?.let { Paise(it).rupees }, appSettings.riskPerTradeBps / 100.0, lotSize)
                                SizeTradeCard(trend, sizing, onEditSizing = { sizingOpen = true }, liveLot = lotSize)
                            }
                        }
                        PortfolioSection.PLANS -> {
                            item { PlansCard(plans, onNew = { planHeld = null; planning = true }, onExit = { exiting = it }, onNote = { noting = it }) }
                            item { PerformanceCard(plans) }
                        }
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

    if (sizingOpen) SizingDialog(appSettings.tradingCapitalPaise?.let(::Paise), appSettings.riskPerTradeBps, onDismiss = { sizingOpen = false }) { c, b ->
        vm.setSizing(c, b); sizingOpen = false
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
        AlertDialog(pos.instrument.label, onDismiss = { alerting = null }) { above, price, note ->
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
                RollingText(shown?.value, shown?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: MISSING,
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
                    val day = MarketCalendar.dayWord(p.pnlDay ?: p.today, p.today).replaceFirstChar(Char::uppercase)
                    Text("$day " + IndianFormat.rupees(t, showPaise = false, signed = true),
                        style = MaterialTheme.typography.labelLarge.merge(NumberStyle), color = pnlColor(t))
                }
            }
            SummaryTiles(p)
            if (s.unpricedInstruments.isNotEmpty()) Note("Lifetime net and hedge values need every price; they show — until prices arrive.")
            if (s.issues.isNotEmpty()) Note("Ledger warnings: " + s.issues.joinToString("; ") { "#${it.txnId}: ${it.message}" })
        }
    }
}

/** Desk KPI tiles under the open P&L: legs, delta, premium, realised and net, hedge and the worst expiry outcome. */
@Composable
private fun SummaryTiles(p: PortfolioState) {
    val s = p.summary
    val signedRs = { x: Paise -> IndianFormat.rupees(x, showPaise = false, signed = true) }
    KpiGrid(buildList {
        if (s.valuations.isNotEmpty()) {
            add { m -> KpiTile("Open legs", "${s.valuations.size}", m, "${s.valuations.sumOf { kotlin.math.abs(it.position.netQty) }} gross qty") }
            add { m ->
                val notional = p.netDelta?.let { d -> p.underlyingPrice?.let { u -> notionalText(d, u) } }
                KpiTile("Net delta", deltaText(p.netDelta)?.let { "$it units" }, m, notional)
            }
        }
        add { m -> KpiTile("Invested premium", rs(s.investedPremium), m) }
        add { m -> KpiTile("Lifetime realised", signedRs(s.lifetimeRealised), m, valueColor = pnlColor(s.lifetimeRealised)) }
        add { m -> KpiTile("Lifetime net", s.lifetimeNet?.let(signedRs), m, valueColor = s.lifetimeNet?.let { pnlColor(it) }) }
        p.hedge?.let { h ->
            add { m -> KpiTile("Hedge coverage", h.coveragePct?.let { "%.0f%%".format(Locale.ROOT, it) } ?: "No exposure", m,
                h.gap?.let(::gapShort), LocalVimanaColors.current.warning) }
            add { m -> KpiTile("Max expiry loss", bound(h.maxExpiryLoss), m,
                h.gap?.let(::gapShort), LocalVimanaColors.current.warning) }
        }
    })
}


@Composable
private fun PositionsCard(p: PortfolioState, plans: List<PlanView>, actions: PositionActions) {
    SectionCard("Positions", trailing = p.summary.valuations.size.takeIf { it > 0 }?.let { "$it open" }) {
        if (p.summary.valuations.isEmpty()) { Note("No open positions."); return@SectionCard }
        Note("Tap a position for its stop, target and actions.")
        var open by rememberSaveable { mutableStateOf<String?>(null) }
        p.summary.valuations.forEachIndexed { i, v ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val pos = v.position
            val key = pos.instrument.key
            val isOpen = open == key
            PositionRow(p, v, isOpen) { open = if (isOpen) null else key }
            ExpandArea(isOpen) {
                PositionExpanded(pos, v.price, p.legs.firstOrNull { it.position.instrument.key == key }?.delta,
                    planFor(pos, plans), p.today, actions)
            }
        }
    }
}

/** One position's summary line; tapping it opens or closes the card. */
@Composable
private fun PositionRow(p: PortfolioState, v: PositionValuation, isOpen: Boolean, onToggle: () -> Unit) {
    val colors = LocalVimanaColors.current
    val pos = v.position
    val key = pos.instrument.key
    val lots = kotlin.math.abs(pos.netQty).toDouble() / pos.instrument.lotSize
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
        .expandToggle(isOpen, onToggle)
        .padding(vertical = 6.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (pos.isLong) "Long" else "Short", if (pos.isLong) colors.gain else colors.loss, if (pos.isLong) colors.gainSoft else colors.lossSoft)
                Text(pos.instrument.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
            Text(
                "${kotlin.math.abs(pos.netQty)} qty · ${"%.2f".format(Locale.ROOT, lots).trimEnd('0').trimEnd('.')} ${if (lots == 1.0) "lot" else "lots"}" +
                    " · avg ${"%,.2f".format(Locale.ROOT, pos.avgPriceRupees ?: 0.0)}",
                style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LegLine(p, key)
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
