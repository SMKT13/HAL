package `in`.smkt.vimana.ui.analysis

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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


internal val TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)
internal fun stamp(source: String, millis: Long) = "$source · ${TIME.format(Instant.ofEpochMilli(millis))}"
internal fun f2(x: Double) = "%,.2f".format(x)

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
    val peers by vm.peers.collectAsStateWithLifecycle()
    var prefill by remember { mutableStateOf<Prefill?>(null) }
    prefill?.let { p -> PrefillDialog(p, { prefill = null }, vm::addTrade) }
    val sections = rememberMarketSections()
    androidx.compose.runtime.CompositionLocalProvider(`in`.smkt.vimana.ui.common.LocalSectionCollapse provides sections) {
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { PriceHero(a, live, connected, marketStatus, myPnl = myPnl) }
            item { ChartCard(a, style, onRange = { vm.range.value = it }, onStyle = { vm.style.value = it }) }
            item { OverviewCard(a.quotes, onOpenSettings, connected, refreshing, vm::refresh) }
            item { AssessmentCard(a) }
            if (a.derivatives != null) item { DerivativesCard(a, { vm.expiry.value = it }) { prefill = it } }
            if (a.fundamentals.isNotEmpty()) item { FundamentalsCard(a) }
            item(key = "history") { HistoryCard(a.history, a.versusNifty, a.moves) }
            item(key = "peers") { PeersCard(peers) }
            if (a.fundamentals.isNotEmpty()) item(key = "financials") { FinancialsCard(a.fundamentals) }
            item(key = "shareholding") { ShareholdingCard(a.fundamentals) }
            if (a.news.isNotEmpty()) item { NewsCard(a, vm::setSaved) }
            // Sections with no data are listed in one line instead of three empty cards.
            val missing = listOfNotNull(
                "option chain".takeIf { a.derivatives == null },
                "fundamentals".takeIf { a.fundamentals.isEmpty() },
                "news".takeIf { a.news.isEmpty() },
            )
            if (missing.isNotEmpty()) item { NotLoadedCard(missing, refreshing, vm::refresh) }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

internal val DAY = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(IST)
internal val DAY_TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)

@Composable
internal fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
