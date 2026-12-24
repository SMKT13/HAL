package `in`.smkt.vimana.ui.analysis

import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import java.time.LocalDate
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyListScope
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.PeersView
import `in`.smkt.vimana.data.upstox.LiveFeed
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.saveable.rememberSaveable
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.plan.ZonesCard
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.analysis.AnalysisViewModel
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale


internal val TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)
internal fun stamp(source: String, millis: Long) = "$source · ${TIME.format(Instant.ofEpochMilli(millis))}"
internal fun f2(x: Double) = "%,.2f".format(Locale.ROOT, x)

@Composable
fun AnalysisScreen(factory: ViewModelProvider.Factory, onOpenSettings: () -> Unit) {
    val vm: AnalysisViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val style by vm.style.collectAsStateWithLifecycle()
    val s = state
    if (s !is Loadable.Ready) { LoadingSkeleton(); return }
    val a = s.value
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val connected by vm.connected.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val marketStatus by vm.marketStatus.collectAsStateWithLifecycle()
    val myPnl by vm.todayPnl.collectAsStateWithLifecycle()
    val holidays by vm.holidays.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { for (m in vm.messages) snackbar.showSnackbar(m) }
    val peers by vm.peers.collectAsStateWithLifecycle()
    var prefill by rememberSaveable(stateSaver = PrefillSaver) { mutableStateOf<Prefill?>(null) }
    prefill?.let { p -> PrefillDialog(p, { prefill = null }, vm::addTrade) }
    val sections = rememberMarketSections()
    // Your price zones from Today's planning report sit with the pivots on Price (1.12.0).
    val planVm: PlanViewModel = viewModel(factory = factory)
    val plan by planVm.report.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(MarketPage.PRICE) }
    val extras = `in`.smkt.vimana.ui.common.LocalShowExtras.current
    // Sections with no data are listed in one line instead of empty cards, on the page they belong to.
    val missing = listOfNotNull(
        "option chain".takeIf { a.derivatives == null && page == MarketPage.FNO },
        "fundamentals".takeIf { a.fundamentals.isEmpty() && page == MarketPage.COMPANY },
        "news".takeIf { a.news.isEmpty() && page == MarketPage.COMPANY },
    )
    androidx.compose.runtime.CompositionLocalProvider(`in`.smkt.vimana.ui.common.LocalSectionCollapse provides sections) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                PillTabs(MarketPage.entries, page, { it.label }, { page = it }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val ui = MarketPageUi(live, connected, marketStatus, myPnl, style, refreshing, peers, plan, onOpenSettings, extras, holidays)
                    marketPage(page, a, ui, vm) { prefill = it }
                    if (missing.isNotEmpty()) item { NotLoadedCard(missing, refreshing, vm::refresh) }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** What the Market pages need besides the analysis state, gathered so the page builder takes few parameters. */
internal class MarketPageUi(
    val live: LiveFeed.Status, val connected: Boolean, val marketStatus: String?, val myPnl: MyPnl?, val style: ChartStyle,
    val refreshing: Boolean, val peers: PeersView, val plan: Loadable<PlanningReport>, val onOpenSettings: () -> Unit,
    val extras: Boolean = true, val holidays: Map<LocalDate, String>? = null,
)

private fun LazyListScope.marketPage(
    page: MarketPage, a: AnalysisState, ui: MarketPageUi, vm: AnalysisViewModel, onPrefill: (Prefill) -> Unit,
) {
    when (page) {
        MarketPage.PRICE -> {
            item { PriceHero(a, ui.live, ui.connected, ui.marketStatus, myPnl = ui.myPnl, holidays = ui.holidays) }
            item { ChartCard(a, ui.style, onRange = { vm.range.value = it }, onStyle = { vm.style.value = it }) }
            item { OverviewCard(a.quotes, ui.onOpenSettings, ui.connected, ui.refreshing, vm::refresh) }
            item { AssessmentCard(a) }
            (ui.plan as? Loadable.Ready)?.value?.let { r -> item(key = "zones") { ZonesCard(r) } }
            item(key = "history") { HistoryCard(a.history, a.versusNifty, a.moves) }
        }
        MarketPage.FNO -> {
            if (a.derivatives != null) item { DerivativesCard(a, { vm.expiry.value = it }, onPrefill) }
        }
        MarketPage.COMPANY -> {
            if (a.fundamentals.isNotEmpty()) item { FundamentalsCard(a) }
            // Extra tools (Settings): the trend rule does not use these, and several rows have no permitted source.
            if (ui.extras) {
                if (a.fundamentals.isNotEmpty()) item(key = "financials") { FinancialsCard(a.fundamentals) }
                item(key = "peers") { PeersCard(ui.peers) }
                item(key = "shareholding") { ShareholdingCard(a.fundamentals) }
            }
            if (a.news.isNotEmpty()) item { NewsCard(a, vm::setSaved) }
        }
    }
}

/** Market's pages (1.12.0): the price and its levels, futures and options, and the company. */
enum class MarketPage(val label: String) { PRICE("Price"), FNO("F&O"), COMPANY("Company") }

internal val DAY = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(IST)
internal val DAY_TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)

@Composable
internal fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
