package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.AlertBlock
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.Tab
import `in`.smkt.vimana.ui.common.ALERTS_BLOCKED_TITLE
import `in`.smkt.vimana.ui.common.AlertBlockNotice
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRows
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.LocalShowExtras
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.alertBlock
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.ui.portfolio.ruleReason
import `in`.smkt.vimana.ui.portfolio.trendColor
import `in`.smkt.vimana.ui.portfolio.trendTag
import java.time.LocalDate

/** Where a tap on Today can lead. */
class TodayNav(val onTab: (Tab) -> Unit = {}, val onTool: (PositionTool) -> Unit = {}, val onRecovery: () -> Unit = {})

/** Prices and signals Today shows beside the planning report. */
class TodayMarket(
    val spot: QuoteEntity? = null, val benchmark: QuoteEntity? = null, val trend: TrendSignal? = null, val idea: TodayIdea? = null,
    /** NSE holidays, so a closed day's price is dated instead of called today's; null until loaded. */
    val holidays: Map<LocalDate, String>? = null,
)

/** The home screen: what is left to recover, the open position and what to do next, on one screen. Details are a tap away. */
@Composable
fun PlanScreen(factory: ViewModelProvider.Factory, nav: TodayNav = TodayNav()) {
    val vm: PlanViewModel = viewModel(factory = factory)
    val state by vm.report.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val phoneAlerts by vm.phoneAlerts.collectAsStateWithLifecycle()
    val spot by vm.spot.collectAsStateWithLifecycle()
    val benchmark by vm.benchmark.collectAsStateWithLifecycle()
    val idea by vm.idea.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    val portfolio by vm.portfolio.collectAsStateWithLifecycle()
    when (val s = state) {
        Loadable.Loading -> LoadingSkeleton()
        is Loadable.Ready -> PlanContent(
            s.value, portfolio, TodayMarket(spot, benchmark, trend, idea, settings.holidays), nav,
            target = settings.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay),
            alertsBlocked = alertBlock(phoneAlerts == true),
        )
    }
}

@Composable
fun PlanContent(
    r: PlanningReport, portfolio: PortfolioState?, market: TodayMarket, nav: TodayNav, target: LocalDate? = null, alertsBlocked: AlertBlock? = null,
) {
    val extras = LocalShowExtras.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        alertsBlocked?.let { b -> item { SectionCard(ALERTS_BLOCKED_TITLE) { AlertBlockNotice(b) } } }
        item { PriceLine(market, r.session) { nav.onTab(Tab.ANALYSIS) } }
        item { RecoveryGlance(r, portfolio, target, nav.onRecovery) }
        portfolio?.let { p -> item { PositionGlance(p, market.trend) { nav.onTab(Tab.PORTFOLIO) } } }
        item { DoNext(r.actions, nav) }
        market.trend?.takeIf(::needsYou)?.let { s ->
            item { TrendRow(s) { nav.onTool(PositionTool.TREND) } }
        }
        if (extras) item { TodayIdeaCard(market.idea) { nav.onTab(Tab.SIGNALS) } }
        item {
            Text("From stored data and your own rules. Not advice; nothing is traded.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Whether the trend rule asks for something today. "Hold" and "wait" stay on Position, where your exit is. */
internal fun needsYou(s: TrendSignal): Boolean =
    s.stale || s.belowWarning || s.action != TrendSignal.Action.HOLD && s.action != TrendSignal.Action.WAIT

/** What the trend rule says today, in one row; tapping opens the full card. */
@Composable
internal fun TrendRow(s: TrendSignal, onOpen: () -> Unit) =
    LinkRows(listOf(Link("Trend rule: " + trendTag(s).lowercase(), ruleReason(s), titleColor = trendColor(s), onClick = onOpen)))
