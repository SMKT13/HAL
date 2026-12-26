package `in`.smkt.vimana.ui.plan

import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.LocalShowExtras
import androidx.compose.material3.HorizontalDivider
import android.content.Context
import androidx.compose.material3.AssistChip
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import `in`.smkt.vimana.ui.common.LocalSectionCollapse
import `in`.smkt.vimana.ui.common.SectionCollapse
import `in`.smkt.vimana.core.planning.ActionKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.analysis.MoveRanges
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
import `in`.smkt.vimana.ui.Tab
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ALERTS_BLOCKED_TITLE
import `in`.smkt.vimana.ui.common.AlertBlockNotice
import `in`.smkt.vimana.ui.common.alertBlock
import `in`.smkt.vimana.data.AlertBlock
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

const val EXPLAIN_QUESTION = "Explain my Today tab: how far I am from recovering my lifetime loss, which action items matter most for my " +
    "open positions and trade plans, and what HAL's support and resistance mean for them."

@Composable
fun PlanScreen(factory: ViewModelProvider.Factory, onExplain: () -> Unit, onOpen: (Tab) -> Unit = {}) {
    val vm: PlanViewModel = viewModel(factory = factory)
    val state by vm.report.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val phoneAlerts by vm.phoneAlerts.collectAsStateWithLifecycle()
    val alertsBlocked = alertBlock(phoneAlerts == true)
    val liveLot by vm.lotSize.collectAsStateWithLifecycle()
    val moves by vm.moves.collectAsStateWithLifecycle()
    val spot by vm.spot.collectAsStateWithLifecycle()
    val benchmark by vm.benchmark.collectAsStateWithLifecycle()
    val idea by vm.idea.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    var editCap by rememberSaveable { mutableStateOf(false) }
    var editTarget by rememberSaveable { mutableStateOf(false) }
    var settingLoss by rememberSaveable { mutableStateOf(false) }
    val details = rememberDetailsFold()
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
                moves = moves,
                events = st?.summary?.realisedEvents.orEmpty(),
                top = TodayTop(spot, idea, onOpen, benchmark, trend, settings.holidays),
                target = settings.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay),
                details = details,
                alertsBlocked = alertsBlocked,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (settingLoss) {
        val lr = st?.lossRecovery
        CarriedLossDialog(
            current = lr?.carriedForward?.takeIf { it.value > 0 },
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
    moves: MoveRanges? = null,
    top: TodayTop? = null,
    target: LocalDate? = null,
    details: SectionCollapse = SectionCollapse(false) {},
    alertsBlocked: AlertBlock? = null,
) {
    val extras = LocalShowExtras.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        alertsBlocked?.let { b -> item { SectionCard(ALERTS_BLOCKED_TITLE) { AlertBlockNotice(b) } } }
        top?.let { t -> item { TickerTiles(t.spot, t.benchmark, t.holidays) { t.onOpen(Tab.ANALYSIS) } } }
        item { AskChip(onExplain) }
        item { RecoveryHero(r, recovery, target) }
        item { ActionsCard(r.actions) }
        top?.trend?.let { s -> item { TodayTrendCard(s) { top.onOpen(Tab.PORTFOLIO) } } }
        if (extras) top?.let { t -> item { TodayIdeaCard(t.idea) { t.onOpen(Tab.SIGNALS) } } }
        // One folded card holds what used to be three: this month's cap, the target pace and the full recovery figures.
        item {
            val notSet = recovery == null || (recovery.startingLoss.value == 0L && recovery.remainingRealised.value == 0L)
            CompositionLocalProvider(LocalSectionCollapse provides { t -> if (t == DETAILS_TITLE && !notSet) details else null }) {
                RecoveryDetails(r, recovery, onSetLoss, onEditCap, events) { PaceRows(r, onEditTarget, liveLot, moves) }
            }
        }
        item {
            Text("Analysis and your own rules, from stored data. Not advice; nothing is traded.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal const val DETAILS_TITLE = "Recovery details"
private const val DETAILS_KEY = "today.open.$DETAILS_TITLE"

/** Open or folded state of "Recovery details", kept on the phone like the Market cards. Folded at first. */
@Composable
private fun rememberDetailsFold(): SectionCollapse {
    val prefs = LocalContext.current.getSharedPreferences("vimana_ui", Context.MODE_PRIVATE)
    var open by remember { mutableStateOf(prefs.getBoolean(DETAILS_KEY, false)) }
    return SectionCollapse(open) { open = !open; prefs.edit { putBoolean(DETAILS_KEY, open) } }
}

/** "Ask about today": opens Ask with a question ready. Nothing is sent until Send is pressed. */
@Composable
private fun AskChip(onExplain: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Ask prepares the question; nothing is sent until you press Send.", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        AssistChip(onClick = onExplain, label = { Text(ASK_LABEL) })
    }
}

internal const val ASK_LABEL = "Ask about today"

/** This month against the cap, the target pace and the full recovery figures, in one card under the hero. */
@Composable
private fun RecoveryDetails(
    r: PlanningReport, recovery: LossRecovery?, onSetLoss: () -> Unit, onEditCap: () -> Unit, events: List<RealisedEvent>,
    pace: @Composable () -> Unit,
) {
    val month = @Composable { MonthRows(r, onEditCap) }
    if (recovery == null) {
        SectionCard(DETAILS_TITLE, trailing = "Market: ${r.session.label}") { month(); pace() }
    } else {
        RecoveryCard(recovery, onSet = onSetLoss, showHeadline = false, events = events, title = DETAILS_TITLE,
            trailing = "Market: ${r.session.label}", top = month, extra = pace)
    }
}

/** Target pace, shown inside the Loss recovery card. */
@Composable
private fun PaceRows(r: PlanningReport, onEditTarget: () -> Unit, lot: Int?, moves: MoveRanges?) {
    val g = r.gap
    g.neededPerMonth?.let {
        ValueRow("Needed per month to target", rs(it))
        ValueRow("Per trading day (≈${RecoveryPlanner.SESSIONS_PER_MONTH} a month)", g.neededPerSession?.let(::rs))
    }
    g.monthsToTarget?.let { ValueRow("Months to target", "$it") }
    Text("Pace is simple division of what is left; it is not a forecast.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    CardAction(onClick = onEditTarget) { Text(if (g.monthsToTarget == null) "Set a target month" else "Change target month") }
    if (g.neededPerMonth != null && !g.goalReached) PaceRealityRows(g.neededPerSession, g.neededPerMonth, lot, moves)
}

/** This month's booked P&L against the monthly loss cap (was the "This month" card). */
@Composable
private fun MonthRows(r: PlanningReport, onEditCap: () -> Unit) {
    val colors = LocalVimanaColors.current
    val guard = r.guard
    Text("This month", style = MaterialTheme.typography.titleSmall)
    ValueRow("Booked this month", IndianFormat.rupees(guard.realisedThisMonth, showPaise = false, signed = true), pnlColor(guard.realisedThisMonth))
    ValueRow("Monthly loss cap", guard.cap?.let(::rs) ?: "Off")
    guard.roomLeft?.let { ValueRow("Room left this month", rs(it), if (guard.status == GuardStatus.OK) null else colors.warning) }
    CardAction(onClick = onEditCap) { Text(if (guard.cap == null) "Set a monthly loss cap" else "Change cap") }
    HorizontalDivider(color = colors.cardBorder)
}

@Composable
private fun ActionsCard(items: List<ActionItem>) {
    val colors = LocalVimanaColors.current
    SectionCard("Needs your attention", trailing = if (items.isEmpty()) null else "${items.size}") {
        if (items.isEmpty()) {
            Text("Nothing needs attention from your positions, plans and rules right now.", style = MaterialTheme.typography.bodyMedium)
        }
        items.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(color = colors.cardBorder)
            // Desk layout: the title with a short tag chip on the right, the detail under it.
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(a.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val fg = when {
                        a.kind == ActionKind.NEAR_TARGET -> colors.gain
                        a.severity == Severity.ALERT -> colors.loss
                        a.severity == Severity.WARN -> colors.warning
                        else -> colors.info
                    }
                    Pill(tagOf(a.kind), fg, fg.copy(alpha = TAG_ALPHA))
                }
                Text(a.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Short chip text for each kind of attention item. */
internal fun tagOf(kind: ActionKind) = when (kind) {
    ActionKind.MONTHLY_CAP_HIT -> "Cap hit"
    ActionKind.MONTHLY_CAP_NEAR -> "Near cap"
    ActionKind.NO_STOP_PLAN -> "No stop"
    ActionKind.NAKED_SHORT_OPTION -> "Uncovered"
    ActionKind.ADDED_TO_LOSER -> "Averaged down"
    ActionKind.NEAR_STOP -> "Near stop"
    ActionKind.NEAR_TARGET -> "Near target"
    ActionKind.EXPIRY_NEAR -> "Expiry"
    ActionKind.EXPIRED_UNSETTLED -> "Settle"
    ActionKind.UNPRICED -> "No price"
    ActionKind.STALE_PRICE -> "Stale"
}

private const val TAG_ALPHA = 0.12f

@Composable
internal fun ZonesCard(r: PlanningReport) {
    val colors = LocalVimanaColors.current
    SectionCard("Price zones", trailing = "HAL spot") {
        r.zonesUnavailable?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.stale) }
        r.zones.forEach { z ->
            VimanaCard {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(z.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).semantics { heading() })
                        if (z.current) Pill("Price is here", colors.gain, colors.gainSoft)
                    }
                    Text(z.scenario, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (r.zones.isNotEmpty()) Text(
            "Levels are from stored daily candles; the high is the highest stored, not necessarily all-time. Scenarios restate your rules.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Today-only rows above the plan cards: HAL price and today's idea, each opening its tab. */
class TodayTop(
    val spot: QuoteEntity?, val idea: TodayIdea?, val onOpen: (Tab) -> Unit, val benchmark: QuoteEntity? = null,
    val trend: `in`.smkt.vimana.core.strategy.TrendSignal? = null,
    /** NSE holidays, so a closed day's price is dated instead of called today's; null until loaded. */
    val holidays: Map<LocalDate, String>? = null,
)
