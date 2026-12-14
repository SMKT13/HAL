package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.portfolio.CarriedLossDialog
import `in`.smkt.vimana.ui.portfolio.RecoveryCard
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.ActionItem
import `in`.smkt.vimana.core.planning.GuardStatus
import `in`.smkt.vimana.core.planning.PlanningEngine
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.planning.Severity
import `in`.smkt.vimana.core.planning.StopRisk
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.accounting.RecoveryPlanner
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.LinearProgressIndicator

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)
private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy")

const val EXPLAIN_QUESTION = "Explain my Plan tab: how far I am from recovering my lifetime loss, which action items matter most for my " +
    "open positions and trade plans, and what HAL's support and resistance mean for them."

@Composable
fun PlanScreen(factory: ViewModelProvider.Factory, onExplain: () -> Unit) {
    val vm: PlanViewModel = viewModel(factory = factory)
    val state by vm.report.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val liveLot by vm.lotSize.collectAsStateWithLifecycle()
    var editCap by rememberSaveable { mutableStateOf(false) }
    var editTarget by rememberSaveable { mutableStateOf(false) }
    var settingLoss by rememberSaveable { mutableStateOf(false) }
    // Loss recovery lives here now (moved from Portfolio); its data and edits still go through the portfolio repository.
    val pvm: PortfolioViewModel = viewModel(factory = factory)
    val portfolio by pvm.state.collectAsStateWithLifecycle()
    val st = (portfolio as? Loadable.Ready)?.value
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(pvm) { for (m in pvm.messages) snackbar.showSnackbar(m) }

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            Loadable.Loading -> LoadingSkeleton()
            is Loadable.Ready -> PlanContent(
                s.value,
                recovery = st?.lossRecovery,
                onSetLoss = { settingLoss = true },
                onEditCap = { editCap = true },
                onEditTarget = { editTarget = true },
                onExplain = { vm.prefillAsk(EXPLAIN_QUESTION); onExplain() },
                liveLot = liveLot,
                events = st?.summary?.realisedEvents.orEmpty(),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (settingLoss) {
        val lr = st?.lossRecovery
        CarriedLossDialog(
            current = lr?.startingLoss?.takeIf { it.value > 0 },
            currentDate = lr?.startDate,
            realisedBefore = { date ->
                st?.summary?.realisedEvents.orEmpty().filter { e -> e.date.isBefore(date) && !LossRecovery.isCarriedForward(e.note) }
                    .let { ev -> ev.size to Paise(ev.sumOf { it.amount.value }) }
            },
            onDismiss = { settingLoss = false },
            onSave = { d, a, n -> pvm.setCarriedLoss(d, a, n); settingLoss = false },
        )
    }
    if (editCap) CapDialog(settings.monthlyLossCapPaise?.let(::Paise), onDismiss = { editCap = false }) { vm.setMonthlyLossCap(it?.value); editCap = false }
    if (editTarget) TargetDialog(settings.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay), onDismiss = { editTarget = false }) {
        vm.setRecoveryTarget(it); editTarget = false
    }
}

@Composable
fun PlanContent(
    r: PlanningReport,
    recovery: LossRecovery?,
    onSetLoss: () -> Unit,
    onEditCap: () -> Unit,
    onEditTarget: () -> Unit,
    onExplain: () -> Unit,
    events: List<RealisedEvent> = emptyList(),
    liveLot: Int? = null,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { RecoveryStrip(r, recovery) }
        item { ActionsCard(r.actions) }
        item { TodayCard(r, onEditCap) }
        if (recovery != null) item {
            RecoveryCard(recovery, onSet = onSetLoss, showHeadline = false, events = events) { PaceRows(r, onEditTarget) }
        }
        item { ZonesCard(r) }
        item { SizeCheckCard(liveLot) }
        item {
            OutlinedButton(onClick = onExplain, modifier = Modifier.fillMaxWidth()) { Text("Explain with Ask Vimana") }
            Text("Opens Ask with a question ready. Nothing is sent until you press Send, and Ask asks before sharing your portfolio.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Text("Analysis and your own rules, from stored data. Not advice; nothing is traded.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One glance: what is left, how far along, and the pace needed if a target is set. */
@Composable
private fun RecoveryStrip(r: PlanningReport, recovery: LossRecovery?) {
    val colors = LocalVimanaColors.current
    val g = r.gap
    VimanaCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (g.goalReached) {
                Pill("Goal reached: lifetime loss is zero", colors.gain, colors.gainSoft)
                return@Column
            }
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) {}) {
                Column(Modifier.weight(1f)) {
                    Text("Still to recover", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(rs(g.remainingRealised), style = MaterialTheme.typography.headlineSmall.merge(NumberStyle),
                        color = if (g.remainingRealised.value > 0) colors.loss else colors.gain)
                }
                g.neededPerMonth?.let {
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Needed per month", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(rs(it), style = MaterialTheme.typography.titleMedium.merge(NumberStyle))
                    }
                }
            }
            recovery?.progress?.let { pr ->
                LinearProgressIndicator(
                    progress = { pr.toFloat() }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.small),
                    color = colors.gain, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, drawStopIndicator = {},
                )
                Text("${"%.1f".format(pr * 100)}% recovered" + when (g.onPace) { true -> " · on pace"; false -> " · behind pace"; null -> "" },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Target pace, shown inside the Loss recovery card. */
@Composable
private fun PaceRows(r: PlanningReport, onEditTarget: () -> Unit) {
    val g = r.gap
    g.neededPerMonth?.let {
        ValueRow("Needed per month to target", rs(it))
        val perSession = Paise((it.value + RecoveryPlanner.SESSIONS_PER_MONTH - 1) /
            RecoveryPlanner.SESSIONS_PER_MONTH)
        ValueRow("Per trading day (≈21 a month)", rs(perSession))
    }
    g.monthsToTarget?.let { ValueRow("Months to target", "$it") }
    Text("Pace is simple division of what is left; it is not a forecast.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = onEditTarget) { Text(if (g.monthsToTarget == null) "Set a target month" else "Change target month") }
}

@Composable
private fun TodayCard(r: PlanningReport, onEditCap: () -> Unit) {
    val colors = LocalVimanaColors.current
    val guard = r.guard
    SectionCard("Today", trailing = "Market: ${r.session.label}") {
        if (guard.status == GuardStatus.HIT) {
            VimanaCard {
                Text("Stop trading this month", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.loss)
                Text("Your monthly loss cap is reached. New trades resume in ${guard.month.plusMonths(1).format(MONTH)}.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        ValueRow("Booked this month", IndianFormat.rupees(guard.realisedThisMonth, showPaise = false, signed = true), pnlColor(guard.realisedThisMonth))
        ValueRow("Monthly loss cap", guard.cap?.let(::rs) ?: "Off")
        guard.roomLeft?.let { ValueRow("Room left this month", rs(it), if (guard.status == GuardStatus.OK) null else colors.warning) }
        TextButton(onClick = onEditCap) { Text(if (guard.cap == null) "Set a monthly loss cap" else "Change cap") }
    }
}

@Composable
private fun ActionsCard(items: List<ActionItem>) {
    val colors = LocalVimanaColors.current
    SectionCard("Action items", trailing = if (items.isEmpty()) null else "${items.size}") {
        if (items.isEmpty()) {
            Text("Nothing needs attention from your positions, plans and rules right now.", style = MaterialTheme.typography.bodyMedium)
        }
        items.forEach { a ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val (label, fg, bg) = when (a.severity) {
                    Severity.ALERT -> Triple("Alert", colors.loss, colors.lossSoft)
                    Severity.WARN -> Triple("Check", colors.warning, colors.warning.copy(alpha = 0.14f))
                    Severity.INFO -> Triple("Info", colors.neutral, colors.neutral.copy(alpha = 0.14f))
                }
                Pill(label, fg, bg)
                Column(Modifier.weight(1f)) {
                    Text(a.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(a.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ZonesCard(r: PlanningReport) {
    val colors = LocalVimanaColors.current
    SectionCard("Price zones", trailing = "HAL spot") {
        r.zonesUnavailable?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.stale) }
        r.zones.forEach { z ->
            VimanaCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(z.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    if (z.current) Pill("Price is here", colors.gain, colors.gainSoft)
                }
                Text(z.scenario, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (r.zones.isNotEmpty()) Text(
            "Levels are from stored daily candles; the high is the highest stored, not necessarily all-time. Scenarios restate your rules.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SizeCheckCard(liveLot: Int?) {
    var entry by rememberSaveable { mutableStateOf("") }
    var stop by rememberSaveable { mutableStateOf("") }
    var lots by rememberSaveable { mutableStateOf("1") }
    var lotSize by rememberSaveable { mutableStateOf("") }
    // Filled from Upstox once known, unless you have typed your own value.
    LaunchedEffect(liveLot) { if (lotSize.isBlank() && liveLot != null) lotSize = liveLot.toString() }
    var premium by rememberSaveable { mutableStateOf("") }
    var hedgeQty by rememberSaveable { mutableStateOf("") }
    var long by rememberSaveable { mutableStateOf(true) }
    val colors = LocalVimanaColors.current

    SectionCard("Size check") {
        Text("Loss if the stop is hit, for a futures trade with an optional put hedge.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(true to "Long", false to "Short").forEachIndexed { i, (v, label) ->
                SegmentedButton(selected = long == v, onClick = { long = v }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(label) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Num("Entry ₹", entry, Modifier.weight(1f)) { entry = it }
            Num("Stop ₹", stop, Modifier.weight(1f)) { stop = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Num("Lots", lots, Modifier.weight(1f), decimal = false) { lots = it }
            Num("Lot size", lotSize, Modifier.weight(1f), decimal = false) { lotSize = it }
        }
        Text(
            when {
                liveLot == null -> "Lot size not loaded yet. Refresh on Analysis, or type it."
                lotSize == liveLot.toString() -> "Lot size $liveLot, from Upstox."
                else -> "Upstox lot size is $liveLot; you entered your own."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Num("Put premium ₹", premium, Modifier.weight(1f)) { premium = it }
            Num("Put qty", hedgeQty, Modifier.weight(1f), decimal = false) { hedgeQty = it }
        }
        val risk = sizeCheck(SizeInputs(entry, stop, lots, lotSize, premium, hedgeQty, long))
        if (risk != null) {
            if (!risk.stopValid) {
                Text("The stop must be ${if (long) "below" else "above"} the entry for a ${if (long) "long" else "short"} trade.", color = colors.loss)
            } else {
                ValueRow("Loss per lot at stop", rs(risk.perLot), colors.loss)
                ValueRow("Futures loss at stop", rs(risk.futuresLoss), colors.loss)
                if (risk.hedgePremium.value > 0) ValueRow("Put premium paid", rs(risk.hedgePremium))
                ValueRow("Worst case if stopped out", rs(risk.worstCase), colors.loss)
                Text("Futures margin is blocked, not spent. Charges are not included.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private data class SizeInputs(
    val entry: String, val stop: String, val lots: String, val lotSize: String,
    val premium: String, val hedgeQty: String, val long: Boolean,
)

/** Null until every field parses; blank hedge fields mean no hedge. */
private fun sizeCheck(i: SizeInputs): StopRisk? {
    fun money(t: String) = runCatching { Paise.of(t) }.getOrNull()?.takeIf { it.value > 0 }
    val e = money(i.entry)
    val s = money(i.stop)
    val n = i.lots.toIntOrNull()?.takeIf { it > 0 }
    val ls = i.lotSize.toIntOrNull()?.takeIf { it > 0 }
    val pr = if (i.premium.isBlank()) Paise.ZERO else money(i.premium)
    val hq = if (i.hedgeQty.isBlank()) 0 else i.hedgeQty.toIntOrNull()?.takeIf { it >= 0 }
    val ready = listOf(e, s, n, ls, pr, hq).all { it != null }
    return if (!ready) null else PlanningEngine.lossAtStop(e!!, s!!, if (i.long) Direction.LONG else Direction.SHORT, ls!!, n!!, pr!!, hq!!)
}

@Composable
internal fun Num(label: String, value: String, modifier: Modifier, decimal: Boolean = true, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))

