package `in`.smkt.vimana.ui.plan

import `in`.smkt.vimana.data.PortfolioState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import `in`.smkt.vimana.core.journal.ResultStory
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.GuardStatus
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.portfolio.CarriedLossDialog
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.portfolio.RecoveryCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)

/** The views of Your HAL story. */
internal enum class StoryView(val label: String) { PAST("Past"), NOW("Now"), AHEAD("Ahead") }

/** Where the rows of Your HAL story lead. */
class StoryNav(val onTrend: () -> Unit, val onPosition: () -> Unit, val onYears: () -> Unit, val onTrades: () -> Unit)

/**
 * "Your HAL story": your result as one line, then one of three views. Past is what was won back and what helped or hurt.
 * Now is where you are, your exit, cover and trend rule, your rules in your own words, then this month's cap, the
 * target month and the full recovery figures. Ahead is how far HAL could move by the end of your contracts and what that leaves.
 * One tap from Today.
 */
@Composable
fun StoryScreen(factory: ViewModelProvider.Factory, nav: StoryNav) {
    val vm: PlanViewModel = viewModel(factory = factory)
    val state by vm.report.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lot by vm.lotSize.collectAsStateWithLifecycle()
    val moves by vm.moves.collectAsStateWithLifecycle()
    // The lifetime loss is kept with the trades, so its data and edits go through the portfolio repository.
    val pvm: PortfolioViewModel = viewModel(factory = factory)
    val portfolio by pvm.state.collectAsStateWithLifecycle()
    val p = (portfolio as? Loadable.Ready)?.value
    val story = remember(p?.summary?.realisedEvents, p?.realised) { storyOf(p) }
    val ahead = rememberAhead(vm, p, settings)
    var view by rememberSaveable { mutableStateOf(StoryView.NOW) }
    var editCap by rememberSaveable { mutableStateOf(false) }
    var editTarget by rememberSaveable { mutableStateOf(false) }
    val trend by vm.trend.collectAsStateWithLifecycle()
    var editExit by rememberSaveable { mutableStateOf(false) }
    var editRules by rememberSaveable { mutableStateOf(false) }
    var settingLoss by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(pvm) { for (m in pvm.messages) snackbar.showSnackbar(m) }
    val target = settings.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay)

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            Loadable.Loading -> LoadingSkeleton()
            is Loadable.Ready -> {
                val details = @Composable {
                    RecoveryDetails(s.value, p?.lossRecovery, { settingLoss = true }, { editCap = true }, p?.summary?.realisedEvents.orEmpty()) {
                        PaceRows(s.value, target, { editTarget = true }, lot, moves)
                    }
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item { PillTabs(StoryView.entries, view, { it.label }, { view = it }) }
                    if (story != null && p != null) item { StoryLineCard(story, p.lossRecovery.lifetimeNet, p.today, ahead?.ranges.orEmpty(), view) }
                    if (view != StoryView.NOW) {
                        item { if (view == StoryView.PAST) PastView(story, PastNav(nav.onYears, nav.onTrades)) else AheadView(ahead) }
                        return@LazyColumn
                    }
                    nowItems(detailsFirst = p?.lossRecovery?.startingLoss?.value == 0L, details) {
                        NowCard(s.value, p, settings.closingLevels, trend, settings.phoneAlerts, NowNav({ editExit = true }, nav.onPosition, nav.onTrend))
                        RulesCard(settings.myRules) { editRules = true }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (settingLoss) SetLossDialog(p, onDismiss = { settingLoss = false }) { d, a, n -> pvm.setCarriedLoss(d, a, n); settingLoss = false }
    if (editExit) ClosingLevelsDialog(settings.closingLevels, onDismiss = { editExit = false }) { a, b, c -> vm.setClosingLevels(a, b, c); editExit = false }
    if (editRules) RulesDialog(settings.myRules, onDismiss = { editRules = false }) { vm.setMyRules(it); editRules = false }
    if (editCap) CapDialog(settings.monthlyLossCapPaise?.let(::Paise), onDismiss = { editCap = false }) { vm.setMonthlyLossCap(it?.value); editCap = false }
    if (editTarget) TargetDialog(target, onDismiss = { editTarget = false }) { vm.setRecoveryTarget(it); editTarget = false }
}

/** The Now view. Before a lifetime loss is entered the recovery [details] come first: Today's link leads here for it. */
private fun LazyListScope.nowItems(detailsFirst: Boolean, details: @Composable () -> Unit, cards: @Composable () -> Unit) {
    if (detailsFirst) item { details() }
    item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { cards() } }
    if (!detailsFirst) item { details() }
}

@Composable
private fun rememberAhead(vm: PlanViewModel, p: PortfolioState?, settings: AppSettings): AheadState? {
    val report by vm.report.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val results by vm.latestResults.collectAsStateWithLifecycle()
    val exit = (report as? Loadable.Ready)?.value?.closing?.exitLevel ?: settings.closingLevels?.exitBelow
    return remember(p, history, settings.holidays, exit, results) { aheadOf(p, history, settings.holidays, exit, results) }
}

private fun storyOf(p: PortfolioState?): ResultStory? = p?.let { ResultStory.of(it.summary.realisedEvents, it.realised) }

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

internal const val DETAILS_TITLE = "Recovery details"

/** This month against the cap, the target pace and the full recovery figures, in one card. */
@Composable
private fun RecoveryDetails(
    r: PlanningReport, recovery: LossRecovery?, onSetLoss: () -> Unit, onEditCap: () -> Unit, events: List<RealisedEvent>,
    pace: @Composable () -> Unit,
) {
    val month = @Composable { MonthRows(r, onEditCap) }
    if (recovery == null) {
        SectionCard(DETAILS_TITLE, trailing = "Market: ${r.session.label}") { month(); pace() }
    } else {
        RecoveryCard(recovery, onSet = onSetLoss, showHeadline = true, events = events, title = DETAILS_TITLE,
            trailing = "Market: ${r.session.label}", top = month, extra = pace)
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
    ValueRow("Monthly loss cap", guard.cap?.let(::rs) ?: "Off")
    guard.roomLeft?.let { ValueRow("Room left this month", rs(it), if (guard.status == GuardStatus.OK) null else colors.warning) }
    CardAction(onClick = onEditCap) { Text(if (guard.cap == null) "Set a monthly loss cap" else "Change cap") }
    HorizontalDivider(color = colors.cardBorder)
}

private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
