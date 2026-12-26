package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.analysis.Bias
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.plan.ZonesCard
import `in`.smkt.vimana.ui.portfolio.compact
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

/** The pages one tap under Market's price. */
enum class MarketTopic(val route: String, val title: String) {
    LEVELS("market/levels", "Support and resistance"),
    INDICATORS("market/indicators", "Indicators"),
    SESSION("market/session", "Futures, Nifty and VIX"),
    HISTORY("market/history", HISTORY_TITLE),
}

@Composable
internal fun topicLinks(a: AnalysisState, onOpen: (MarketTopic) -> Unit): List<Link> {
    val colors = LocalVimanaColors.current
    val bias = a.assessment?.bias
    fun price(key: String) = a.quotes[key]?.let { IndianFormat.price(Paise(it.lastPaise)) }
    val session = listOfNotNull(price(MarketKeys.NIFTY_50)?.let { "Nifty $it" }, price(MarketKeys.INDIA_VIX)?.let { "VIX $it" }).joinToString(" · ")
    return listOf(
        Link(MarketTopic.LEVELS.title, "Pivots and your price zones") { onOpen(MarketTopic.LEVELS) },
        Link(MarketTopic.INDICATORS.title, "RSI, MACD and what they add up to", bias?.let(::biasWord),
            when (bias) { Bias.BULLISH -> colors.gain; Bias.BEARISH -> colors.loss; else -> null }) { onOpen(MarketTopic.INDICATORS) },
        Link(MarketTopic.SESSION.title, session.ifEmpty { "No prices yet" }) { onOpen(MarketTopic.SESSION) },
        Link(MarketTopic.HISTORY.title, "Big falls, each year, and HAL against Nifty") { onOpen(MarketTopic.HISTORY) },
    )
}

/** One of the pages under Market. [vm] is Market's own, so the page opens with what is already loaded. */
@Composable
fun MarketTopicScreen(factory: ViewModelProvider.Factory, vm: AnalysisViewModel, topic: MarketTopic) {
    val planVm: PlanViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val plan by planVm.report.collectAsStateWithLifecycle()
    val myPnl by vm.todayPnl.collectAsStateWithLifecycle()
    val a = (state as? Loadable.Ready)?.value
    if (a == null) { LoadingSkeleton(); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (topic) {
            MarketTopic.LEVELS -> {
                item { PivotCard(a) }
                (plan as? Loadable.Ready)?.value?.let { r -> item { ZonesCard(r) } }
            }
            MarketTopic.INDICATORS -> item { AssessmentCard(a) }
            MarketTopic.SESSION -> { item { OtherPricesCard(a) }; item { SessionCard(a, myPnl) } }
            MarketTopic.HISTORY -> item { HistoryCard(a.history, a.versusNifty, a.moves) }
        }
    }
}

@Composable
private fun PivotCard(a: AnalysisState) = SectionCard("Support and resistance", trailing = "HAL spot") {
    val t = a.snapshot
    if (t == null && a.pivots == null) { Note("No daily price history stored yet."); return@SectionCard }
    ValueRow("Nearest support", t?.nearestSupport?.let(::f2))
    ValueRow("Nearest resistance", t?.nearestResistance?.let(::f2))
    PivotStrip(a.pivots, a.pivotSession)
}

/** HAL's own session: previous close, open, the day's high and low, volume, and what your positions made. */
@Composable
private fun SessionCard(a: AnalysisState, myPnl: MyPnl?) {
    val spot = a.quotes[MarketKeys.SPOT]
    val day = a.ranges?.day
    SectionCard("HAL session") {
        StatGrid(listOf(
            { m -> StatTile("Previous close", spot?.previousClosePaise?.let { "₹" + IndianFormat.price(Paise(it)) }, m) },
            { m -> StatTile("Open", a.ranges?.open?.let(::rupeePrice), m) },
            { m -> StatTile("Day high", day?.high?.let(::rupeePrice), m) },
            { m -> StatTile("Day low", day?.low?.let(::rupeePrice), m) },
            { m -> StatTile("Volume (spot)", spot?.volume?.let { IndianFormat.compact(it) }, m) },
        ))
        MyPnlChip(myPnl)
    }
}

/** "Your P&L today" (or the last session's, with its date) from the accounting engine; nothing when there are no positions or it is unknown. */
@Composable
private fun MyPnlChip(my: MyPnl?) {
    val p = my?.amount ?: return
    val colors = LocalVimanaColors.current
    Pill("Your P&L ${my.day} " + IndianFormat.rupees(p, showPaise = false, signed = true),
        if (p.value >= 0) colors.gain else colors.loss, if (p.value >= 0) colors.gainSoft else colors.lossSoft)
}
