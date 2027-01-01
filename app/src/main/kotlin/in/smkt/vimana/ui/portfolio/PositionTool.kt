package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.HedgeAnalysis
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.PlanView
import `in`.smkt.vimana.data.PlansState
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.PriceAlertEntity
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.plan.EXIT_TITLE
import `in`.smkt.vimana.ui.plan.ExitText
import `in`.smkt.vimana.ui.plan.ExitTone
import `in`.smkt.vimana.ui.plan.lotsCovered
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.util.Locale

/** The pages one tap under Position. */
enum class PositionTool(val route: String, val title: String) {
    TREND("position/trend", "Exit and re-entry"),
    WHAT_IF("position/what-if", "What if HAL moves"),
    /** One tap under [WHAT_IF], not in Position's own list. */
    PAYOFF("position/payoff", "Payoff chart and table"),
    HEDGE("position/hedge", "Hedge"),
    ROLL("position/roll", "Roll to a later month"),
    SIZE("position/size", "Size a new trade"),
    DETAILS("position/details", "Position details"),
    PLANS("position/plans", "Trade plans"),
}

/** The tools that have something to show for this book, in the order they are listed. */
internal fun toolsFor(p: PortfolioState): List<PositionTool> = buildList {
    if (p.payoff != null) add(PositionTool.WHAT_IF)
    if (p.hedge != null || p.finder != null) add(PositionTool.HEDGE)
    if (p.legs.any { it.position.instrument.type == InstrumentType.FUTURE }) add(PositionTool.ROLL)
    add(PositionTool.SIZE)
    if (p.legs.isNotEmpty() || p.transactions.isNotEmpty()) add(PositionTool.DETAILS)
    add(PositionTool.PLANS)
}

/** The question each group of pages answers, in the order Position shows them. */
private val TOOL_GROUPS = listOf(
    "Look closer" to setOf(PositionTool.WHAT_IF, PositionTool.DETAILS, PositionTool.PLANS),
    "Change your position" to setOf(PositionTool.HEDGE, PositionTool.ROLL, PositionTool.SIZE),
)

/** [toolLinks] under their headings; a heading with no page to lead to is left out. */
internal fun toolGroups(p: PortfolioState, plans: PlansState?, onOpen: (PositionTool) -> Unit): List<Pair<String, List<Link>>> {
    val tools = toolsFor(p)
    return TOOL_GROUPS.map { (title, group) -> title to toolLinks(tools.filter { it in group }, p, plans, onOpen) }.filter { it.second.isNotEmpty() }
}

private fun toolLinks(tools: List<PositionTool>, p: PortfolioState, plans: PlansState?, onOpen: (PositionTool) -> Unit): List<Link> = tools.map { t ->
    val (sub, value) = when (t) {
        PositionTool.WHAT_IF -> "What would be left at any price, and the dates ahead" to null
        PositionTool.HEDGE -> (lotsCovered(p)?.detail ?: "Cost, cover and other puts") to (lotsCovered(p)?.value ?: p.hedge?.let(::coverText))
        PositionTool.ROLL -> "Move your futures to the next contract" to null
        PositionTool.SIZE -> "Lots that fit your capital and risk" to null
        PositionTool.DETAILS -> "Totals, each leg, last 30 days and Greeks" to null
        PositionTool.PLANS -> "Stops, targets and how well you kept them" to
            plans?.plans?.count { it.openQty > 0 }?.takeIf { it > 0 }?.let { "$it open" }
        PositionTool.TREND, PositionTool.PAYOFF -> null to null
    }
    Link(t.title, sub, value) { onOpen(t) }
}

/** The exit on a closing price as Position shows it, and what opens its form. */
internal class CloseExit(val text: ExitText, val onEdit: () -> Unit)

/** "Your exit": the closing price, an any-time alert for each futures or share holding, then the trend rule. */
@Composable
internal fun exitLinks(
    p: PortfolioState, plans: List<PlanView>, trend: TrendSignal?, close: CloseExit?, onOpen: (PositionTool) -> Unit, onSetLevel: (Position) -> Unit,
): List<Link> {
    val colors = LocalVimanaColors.current
    val onClose = close?.let { c ->
        Link(EXIT_TITLE, c.text.detail, c.text.value, when (c.text.tone) {
            ExitTone.OUT -> colors.loss
            ExitTone.NEAR -> colors.warning
            ExitTone.PLAIN -> if (c.text.unset) colors.info else null
        }, onClick = c.onEdit)
    }
    val rule = trend?.let { s ->
        Link("Trend rule: " + trendTag(s).lowercase(), ruleReason(s),
            titleColor = trendColor(s)) { onOpen(PositionTool.TREND) }
    }
    val levels = p.summary.valuations.map { it.position }.filter { it.instrument.type in LINEAR && it !in p.expiredOpen }.map { pos ->
        val e = exitLevel(pos, plans, p.alerts, p.alertIssues.keys)
        Link("${plainName(pos.instrument)} price alert", e?.second ?: "Tells you as soon as HAL reaches a price, at any time of day",
            e?.first?.let { IndianFormat.price(it) } ?: "Set", if (e == null) colors.info else null) { onSetLevel(pos) }
    }
    return listOfNotNull(onClose) + levels + listOfNotNull(rule)
}

/** Cover with its end date when the puts end before the futures, so "100%" is never read as lasting for the whole trade. */
internal fun coverText(h: HedgeAnalysis): String? = h.coveragePct?.let {
    "%.0f%% ".format(Locale.ROOT, it) + (h.gap?.let { g -> gapShort(g).removePrefix("Only ") } ?: "covered")
}

/** Why the rule says what it says, in one line. */
internal fun ruleReason(s: TrendSignal): String = when {
    s.stale -> TrendView.headline(s)
    s.action == TrendSignal.Action.EXIT -> "The 20-day average closed ${if (s.trendUp) "above" else "below"} the 50-day."
    s.belowWarning -> "HAL closed below the warning line: consider cutting futures size."
    else -> TrendView.next(s)
}

private val LINEAR = setOf(InstrumentType.FUTURE, InstrumentType.EQUITY)

/**
 * Where the owner said they would get out: the stop of the position's open plan, else the nearest live price alert on its losing
 * side. The second value says which it is. Null when neither is set.
 */
internal fun exitLevel(pos: Position, plans: List<PlanView>, alerts: List<PriceAlertEntity>, brokenAlerts: Set<Long>): Pair<Paise, String>? {
    planFor(pos, plans)?.plan?.stopLoss?.let { return it to "The stop in your trade plan" }
    val side = if (pos.isLong) "BELOW" else "ABOVE"
    val live = alerts.filter { it.legKey == pos.instrument.key && it.direction == side && it.firedAtMillis == null && it.id !in brokenAlerts }
    val nearest = if (pos.isLong) live.maxByOrNull { it.levelPaise } else live.minByOrNull { it.levelPaise }
    return nearest?.let { Paise(it.levelPaise) to "Alerts you if HAL ${if (pos.isLong) "falls" else "rises"} to it" }
}

/** What the pages under Position read, and the forms they can open. */
private class ToolState(
    val plans: PlansState?, val trend: TrendSignal?, val settings: AppSettings, val lotSize: Int?,
    val onSizing: () -> Unit, val onNewPlan: () -> Unit, val onExit: (PlanView) -> Unit, val onNote: (PlanView) -> Unit,
)

/** One of the pages under Position, with the forms its cards can open. */
@Composable
fun PositionToolScreen(factory: ViewModelProvider.Factory, tool: PositionTool) {
    if (tool == PositionTool.PAYOFF) { PayoffScreen(factory); return }
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lotSize by vm.lotSize.collectAsStateWithLifecycle()
    // Open forms are kept by id, so they come back after the app lock closes and opens (LockGate).
    val planId = { v: PlanView -> v.entity.id.toString() }
    var exiting by rememberOpenForm(plans?.plans, planId)
    var noting by rememberOpenForm(plans?.plans, planId)
    var planning by rememberSaveable { mutableStateOf(false) }
    var sizingOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { for (m in vm.messages) snackbar.showSnackbar(m) }
    Box(Modifier.fillMaxSize()) {
        val p = (state as? Loadable.Ready)?.value
        val s = ToolState(plans, trend, settings, lotSize, { sizingOpen = true }, { planning = true }, { exiting = it }, { noting = it })
        if (p == null) LoadingSkeleton() else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                toolCards(tool, p, s)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (sizingOpen) SizingDialog(settings.tradingCapitalPaise?.let(::Paise), settings.riskPerTradeBps, onDismiss = { sizingOpen = false }) { c, b ->
        vm.setSizing(c, b); sizingOpen = false
    }
    if (planning) PlanDialog(onDismiss = { planning = false }, onSave = { f -> vm.createPlan(f).also { if (it.isEmpty()) planning = false } })
    exiting?.let { v -> ExitDialog(v, onDismiss = { exiting = null }, onSave = { d, p, q, c -> vm.recordExit(v, d, p, q, c); exiting = null }) }
    noting?.let { v -> NoteDialog(v, onDismiss = { noting = null }, onSave = { t -> vm.addNote(v.entity.id, t); noting = null }) }
}

private fun LazyListScope.toolCards(tool: PositionTool, p: PortfolioState, s: ToolState) {
    when (tool) {
        PositionTool.TREND -> item {
            if (s.trend == null) EmptyState("No signal yet", "The trend rule needs 51 daily HAL prices. Refresh on Market.")
            else TrendCard(s.trend, p.netDelta, TrendView.exposure(p).second, showSizing = false)
        }
        PositionTool.HEDGE -> item { HedgePage(p) }
        PositionTool.ROLL -> item { if (p.rollovers.isEmpty()) NothingToRoll() else RolloverCard(p) }
        PositionTool.SIZE -> item {
            val sizing = Sizing(s.settings.tradingCapitalPaise?.let { Paise(it).rupees }, s.settings.riskPerTradeBps / BPS, s.lotSize)
            SizeTradeCard(s.trend, sizing, onEditSizing = s.onSizing, liveLot = s.lotSize)
        }
        PositionTool.DETAILS -> {
            item { TotalsCard(p) }
            if (p.summary.pricedCount > 0) item { LegsCard(p) }
            item { MtmSparklineCard(p.mtmHistory) }
            item { ExposureCard(p) }
        }
        PositionTool.PLANS -> {
            item { PlansCard(s.plans, onNew = s.onNewPlan, onExit = s.onExit, onNote = s.onNote) }
            item { PerformanceCard(s.plans) }
        }
        PositionTool.WHAT_IF, PositionTool.PAYOFF -> Unit // AheadScreen and PayoffScreen, pages of their own
    }
}

@Composable
private fun HedgePage(p: PortfolioState) =
    if (p.hedge == null && p.finder == null) EmptyState("Nothing to hedge", "Appears when you hold an open HAL position.") else HedgeCard(p)

@Composable
private fun NothingToRoll() = EmptyState("No roll due yet",
    "The cost of rolling appears here from 10 days before your futures expire. To record a roll now, open Position, tap the futures, then Roll.")

private const val BPS = 100.0
