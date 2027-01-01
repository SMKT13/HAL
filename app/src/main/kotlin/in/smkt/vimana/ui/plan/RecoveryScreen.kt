package `in`.smkt.vimana.ui.plan

import `in`.smkt.vimana.data.PortfolioState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.accounting.RecoveryPlanner
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.GuardStatus
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRows
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.portfolio.CarriedLossDialog
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.ui.portfolio.RecoveryCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)

/** Where the links at the foot of Recovery lead. */
class RecoveryNav(val onJournal: () -> Unit, val onWhatIf: () -> Unit)

/**
 * "Recovery", one tap from Today: what is left with and without your open trades, this month against the cap, the target
 * month and whether its pace is realistic. How you got here is on Journal; what HAL's moves would leave is under Position.
 */
@Composable
fun RecoveryScreen(factory: ViewModelProvider.Factory, nav: RecoveryNav) {
    val vm: PlanViewModel = viewModel(factory = factory)
    val state by vm.report.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lot by vm.lotSize.collectAsStateWithLifecycle()
    val moves by vm.moves.collectAsStateWithLifecycle()
    // The lifetime loss is kept with the trades, so its data and edits go through the portfolio repository.
    val pvm: PortfolioViewModel = viewModel(factory = factory)
    val portfolio by pvm.state.collectAsStateWithLifecycle()
    val p = (portfolio as? Loadable.Ready)?.value
    var editCap by rememberSaveable { mutableStateOf(false) }
    var editTarget by rememberSaveable { mutableStateOf(false) }
    var settingLoss by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(pvm) { for (m in pvm.messages) snackbar.showSnackbar(m) }
    val target = settings.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay)

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            Loadable.Loading -> LoadingSkeleton()
            is Loadable.Ready -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    RecoveryDetails(s.value, p?.lossRecovery, { settingLoss = true }, { editCap = true }, p?.summary?.realisedEvents.orEmpty()) {
                        PaceRows(s.value, target, { editTarget = true }, lot, moves)
                    }
                }
                item { LinkRows(recoveryLinks(p, nav)) }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (settingLoss) SetLossDialog(p, onDismiss = { settingLoss = false }) { d, a, n -> pvm.setCarriedLoss(d, a, n); settingLoss = false }
    if (editCap) CapDialog(settings.monthlyLossCapPaise?.let(::Paise), onDismiss = { editCap = false }) { vm.setMonthlyLossCap(it?.value); editCap = false }
    if (editTarget) TargetDialog(target, onDismiss = { editTarget = false }) { vm.setRecoveryTarget(it); editTarget = false }
}

private fun recoveryLinks(p: PortfolioState?, nav: RecoveryNav): List<Link> = listOfNotNull(
    Link("How you got here", "Your result over time, in Journal", onClick = nav.onJournal),
    Link(PositionTool.WHAT_IF.title, "What would be left at any price", onClick = nav.onWhatIf).takeIf { p?.payoff != null },
)

@Composable
private fun SetLossDialog(p: PortfolioState?, onDismiss: () -> Unit, onSave: (LocalDate, Paise, String) -> Unit) {
    val events = p?.summary?.realisedEvents.orEmpty()
    CarriedLossDialog(
        current = p?.lossRecovery?.carriedForward?.takeIf { it.value > 0 },
        currentDate = p?.lossRecovery?.startDate,
        realisedBefore = { date ->
            events.filter { e -> e.date.isBefore(date) && !LossRecovery.isCarriedForward(e.note) }.let { ev -> ev.size to Paise(ev.sumOf { it.amount.value }) }
        },
        onDismiss = onDismiss, onSave = onSave,
    )
}

private const val DETAILS_TITLE = "Loss recovery"

/** This month against the cap, the target pace and the full recovery figures, in one card. */
@Composable
private fun RecoveryDetails(
    r: PlanningReport, recovery: LossRecovery?, onSetLoss: () -> Unit, onEditCap: () -> Unit, events: List<RealisedEvent>,
    pace: @Composable () -> Unit,
) {
    val month = @Composable { MonthRows(r, onEditCap) }
    if (recovery == null) {
        SectionCard(DETAILS_TITLE) { month(); pace() }
    } else {
        RecoveryCard(recovery, onSet = onSetLoss, showHeadline = true, events = events, title = DETAILS_TITLE,
            trailing = null, extra = { pace(); HorizontalDivider(color = LocalVimanaColors.current.cardBorder); month() })
    }
}

/** Target pace, shown inside the Loss recovery card. */
@Composable
private fun PaceRows(r: PlanningReport, target: LocalDate?, onEditTarget: () -> Unit, lot: Int?, moves: MoveRanges?) {
    val g = r.gap
    target?.let { ValueRow("Target month", it.format(MONTH_YEAR)) }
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
    if (guard.cap == null) ValueRow("Monthly loss cap", "Off") else CapBar(guard)
    guard.roomLeft?.let { ValueRow("Room left this month", rs(it), if (guard.status == GuardStatus.OK) null else colors.warning) }
    CardAction(onClick = onEditCap) { Text(if (guard.cap == null) "Set a monthly loss cap" else "Change cap") }
}

private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
