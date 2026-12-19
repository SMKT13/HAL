package `in`.smkt.vimana.ui.signals

import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.StatGrid
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.Briefing
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.signals.Scorecard
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.SignalsState
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.signals.SignalsViewModel
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.time.format.DateTimeFormatter
import `in`.smkt.vimana.core.market.DayStatus
import `in`.smkt.vimana.core.signals.CostRule
import `in`.smkt.vimana.core.signals.DashboardFilter
import `in`.smkt.vimana.core.signals.Signal
import `in`.smkt.vimana.core.signals.TrackerState
import `in`.smkt.vimana.core.signals.YourTrade
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.data.IssueStatus
import `in`.smkt.vimana.data.export.CsvExports
import `in`.smkt.vimana.ui.common.CsvExportButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.LiveRegionMode
import java.time.LocalDate
import `in`.smkt.vimana.core.analysis.EventStudy
import java.util.Locale

internal val DAY = DateTimeFormatter.ofPattern("d MMM")
internal val TIME = DateTimeFormatter.ofPattern("d MMM HH:mm")
internal const val PERCENT = 100

@Composable
fun SignalsScreen(factory: ViewModelProvider.Factory) {
    val vm: SignalsViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    when (val s = state) {
        Loadable.Loading -> LoadingSkeleton()
        is Loadable.Ready -> {
            val lab by vm.lab.collectAsStateWithLifecycle()
            val labRunning by vm.labRunning.collectAsStateWithLifecycle()
            val labError by vm.labError.collectAsStateWithLifecycle()
            val filter by vm.filter.collectAsStateWithLifecycle()
            val calendar by vm.calendar.collectAsStateWithLifecycle()
            val finding by vm.finding.collectAsStateWithLifecycle()
            val pastDays by vm.pastDays.collectAsStateWithLifecycle()
            val aiVm: AiBriefingViewModel = viewModel(factory = factory)
            val aiHistory by aiVm.history.collectAsStateWithLifecycle()
            val aiBusy by aiVm.busy.collectAsStateWithLifecycle()
            val aiMsg by aiVm.message.collectAsStateWithLifecycle()
            val aiConsent by aiVm.consent.collectAsStateWithLifecycle()
            SignalsContent(s.value, settings.signalCostPaise, busy, msg, vm::update, vm::setCost,
                TakeActions(vm::recordTake, vm::removeTake), LabUi(lab, labRunning, labError, vm::runCustomLab, vm::runLab),
                BriefingUi(calendar, finding, vm::findLive),
                DashboardUi(filter, vm::setFilter),
                AiBriefingUi(aiHistory, aiBusy, aiMsg, aiConsent, aiVm::generate, aiVm::cancelConsent) { item, option -> aiVm.send(item, option) },
                ManualUi(s.value.contract, vm::addManual, vm::importManual) { vm.message.value = it },
                pastDays = pastDays)
        }
    }
}

internal class TakeActions(
    val record: (Signal, String, String, String, String) -> Unit,
    val remove: (Long) -> Unit,
)

@Suppress("LongParameterList")
@Composable
internal fun SignalsContent(
    s: SignalsState, costPaise: Long, busy: Boolean, msg: String?, onUpdate: () -> Unit, onCost: (Long) -> Unit, takes: TakeActions,
    lab: LabUi, briefing: BriefingUi = BriefingUi(null, false) {}, dashboard: DashboardUi = DashboardUi(DashboardFilter(), {}),
    ai: AiBriefingUi? = null,
    manual: ManualUi? = null,
    pastDays: EventStudy? = null,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { IdeasHeader(briefing.calendar, Scorecard.of(s.ledger).trades, busy, msg, onUpdate) }
        item { WindowsCard(briefing) }
        s.post?.let { p -> item { PostCard(p) } } ?: s.live?.let { l -> item { LiveCard(l) } }
        item { BriefingCard(s.briefing, s.contract?.label, s.issueStatus) }
        item { InputsCard(s.inputs, briefing.calendar?.status == DayStatus.OPEN) }
        pastDays?.let { p -> item(key = "past-days") { PastDaysCard(p) } }
        ai?.let { a -> item(key = "ai-briefing") { AiBriefingCard(a) } }
        val latestDay = s.ledger.firstOrNull()?.signal?.issuedAt?.atZone(IST)?.toLocalDate()
        s.ledger.filter { it.signal.issuedAt.atZone(IST).toLocalDate() == latestDay }.forEach { x ->
            item(key = "card-${x.signal.id}") {
                SignalCard(x, s.yours.firstOrNull { it.signal.id == x.signal.id }, s.takes[x.signal.id], costPaise, takes,
                    s.events[x.signal.issuedAt.atZone(IST).toLocalDate()])
            }
        }
        manual?.let { m -> item(key = "manual") { ManualCard(m) } }
        item { DashboardCard(s.ledger, dashboard, s.events) }
        item { CompareCard(s.ledger, dashboard) }
        item { YourScorecard(s) }
        item { LabCard(lab) }
        item { CostCard(costPaise, onCost) }
        if (s.ledger.isNotEmpty()) {
            item { Text("Ledger", style = MaterialTheme.typography.titleMedium) }
            item {
                CsvExportButton("Export tracker (CSV)", "vimana-tracker-${LocalDate.now(IST)}.csv") {
                    CsvExports.tracker(s.ledger)
                }
            }
            items(s.ledger, key = { it.signal.id }) { LedgerRow(it) }
        }
    }
}

@Composable
internal fun BriefingCard(b: Briefing?, contract: String?, status: IssueStatus? = null) {
    if (b == null) {
        EmptyState("No briefing yet", status?.text ?: "Needs Upstox data for the HAL future and its option chain. Tap Update now.")
        return
    }
    SectionCard("Pre-market briefing", trailing = contract) {
        IssueLine(status)
        ValueRow("Bias", b.bias.label)
        ValueRow("Regime", b.regime)
        val lv = b.levels
        ValueRow("Pivot", lv?.pivot?.let(::rs))
        ValueRow("R1 / R2", lv?.let { "${rs(it.r1)} / ${rs(it.r2)}" })
        ValueRow("S1 / S2", lv?.let { "${rs(it.s1)} / ${rs(it.s2)}" })
        ValueRow("Spot 20-day average", b.sma20?.let(::rs))
        b.reasons.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text("GIFT Nifty, global cues and IV percentile: unavailable (no permitted source yet).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
@Suppress("LongParameterList")
internal fun SignalCard(
    x: ScoredSignal, yours: ScoredSignal?, take: YourTrade?, costPaise: Long, actions: TakeActions,
    event: List<String>?,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) {
        TakeDialog(x.signal, take, costPaise, onDismiss = { editing = false }) { e, l, ex, ch ->
            actions.record(x.signal, e, l, ex, ch)
            editing = false
        }
    }
    val s = x.signal
    val riskPerLot = s.riskAtStop
    val title = (if (s.isOption) "Option" else "Futures") + " · " + s.source.label
    SectionCard("$title signal · ${s.issuedAt.atZone(IST).format(DAY)}", trailing = status(x.outcome)) {
        if (s.isOption) {
            ValueRow("Contract", "Buy ${s.instrument.label} · lot ${s.instrument.lotSize}")
            Text("Levels below are on ${s.levelsOn?.label}. Most you can lose is the premium paid.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            ValueRow("Contract", "${s.instrument.label} · ${s.side.name.lowercase().replaceFirstChar { it.uppercase() }} · lot ${s.instrument.lotSize}")
        }
        val long = s.levelSide == Direction.LONG
        val edge = if (long) s.entryHigh.value else s.entryLow.value
        val risk = kotlin.math.abs(edge - s.stop.value)
        val colors = LocalVimanaColors.current
        // Desk layout: the entry zone on its own row (two prices don't fit half a narrow phone), then stop, risk and the targets
        // as a grid, stop in red and targets in green with their reward : risk.
        ValueRow("Entry zone", "${IndianFormat.price(s.entryLow)} – ${IndianFormat.price(s.entryHigh)}")
        StatGrid(listOfNotNull(
            { m: Modifier -> StatTile("Stop-loss", IndianFormat.price(s.stop), m, valueColor = colors.loss) },
            if (s.isOption) null else { m: Modifier -> StatTile("Risk per lot", IndianFormat.rupees(riskPerLot, showPaise = false), m) },
            { m: Modifier -> TargetTile("Target 1", s.target1, edge, risk, m) },
            { m: Modifier -> TargetTile("Target 2", s.target2, edge, risk, m) },
        ))
        ValueRow("Entry valid", s.validity.label)
        when (val o = x.outcome) {
            is Outcome.Live -> {
                val px = o.entryPrice?.let(IndianFormat::price) ?: "price not stored yet"
                ValueRow("Filled", "$px at ${o.entryTime.atZone(IST).format(TIME)}")
            }
            is Outcome.Closed -> {
                ValueRow("Filled", "${IndianFormat.price(o.entryPrice)} at ${o.entryTime.atZone(IST).format(TIME)}")
                ValueRow("Exit", "${IndianFormat.price(o.exitPrice)} · ${o.reason.label} · ${o.exitTime.atZone(IST).format(TIME)}")
                if (s.rules.costs == CostRule.CHARGES_AND_SLIPPAGE) CostRows(o)
                ValueRow("Result", IndianFormat.rupees(o.net, showPaise = false, signed = true), pnlColor(o.net))
                ValueRow("Data check", "${(o.completeness * PERCENT).toInt()}% of 1-minute bars · ${s.rules.id}")
            }
            else -> Unit
        }
        Text(s.reason, style = MaterialTheme.typography.bodySmall)
        event?.let { Text("Possible event day: ${it.first()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
        YourTradeRows(yours, take)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editing = true }) { Text(if (take == null) "Took it" else "Edit my trade") }
            if (take != null) TextButton(onClick = { actions.remove(s.id) }) { Text("Remove") }
        }
    }
}

/** A target in green with its reward : risk from the entry edge under it. */
@Composable
private fun TargetTile(label: String, target: Paise, edge: Long, risk: Long, modifier: Modifier) =
    StatTile(label, IndianFormat.price(target), modifier, sub = rr(kotlin.math.abs(target.value - edge), risk), valueColor = LocalVimanaColors.current.gain)

internal fun status(o: Outcome) = TrackerState.of(o).label

internal fun rs(v: Double) = IndianFormat.price(Paise.ofRupees(v))
internal fun pct(v: Double) = "${(v * PERCENT).toInt()}%"
internal fun rr(reward: Long, risk: Long) = if (risk > 0) String.format(Locale.ROOT, "%.1fR", reward.toDouble() / risk) else "—"


/** Gross, charges, slippage and excursions of a v3.1 result. */
@Composable
private fun CostRows(o: Outcome.Closed) {
    ValueRow("Gross", IndianFormat.rupees(o.gross, signed = true))
    ValueRow("Charges", "−${IndianFormat.rupees(o.costs.fees)}")
    ValueRow("Slippage", "−${IndianFormat.rupees(o.costs.slippage)}")
    o.excursion?.let { ValueRow("MFE / MAE per unit", "${IndianFormat.price(it.mfe)} / ${IndianFormat.price(it.mae)}") }
}

/** Today's idea: issued, or the plain reason it was not, with when it was last checked. */
@Composable
private fun IssueLine(status: IssueStatus?) {
    val text = status?.let { "${it.text} Checked ${it.checkedAt.atZone(IST).format(TIME)}." }
        ?: "Not checked yet since the app opened. Tap Update now."
    Text(
        "Today's idea: $text",
        style = MaterialTheme.typography.bodyMedium,
        color = if (status?.issued == true) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { this.liveRegion = LiveRegionMode.Polite },
    )
}
