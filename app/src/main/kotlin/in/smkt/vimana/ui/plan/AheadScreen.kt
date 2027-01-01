package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.journal.ResultStory
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRows
import `in`.smkt.vimana.ui.common.LoadingSkeleton

/**
 * "What if HAL moves", under Position: your result as one line with how far it could go, what would be left at the price
 * on the slider, how far HAL moved before and the dates that matter. The payoff chart and table are one tap further.
 */
@Composable
fun AheadScreen(factory: ViewModelProvider.Factory, onPayoff: () -> Unit) {
    val vm: PlanViewModel = viewModel(factory = factory)
    val report by vm.report.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val results by vm.latestResults.collectAsStateWithLifecycle()
    val portfolio by vm.portfolio.collectAsStateWithLifecycle()
    val r = (report as? Loadable.Ready)?.value
    val p = portfolio
    if (r == null || p == null) { LoadingSkeleton(); return }
    val exit = r.closing?.exitLevel ?: settings.closingLevels?.exitBelow
    val ahead = remember(p, history, settings.holidays, exit, results) { aheadOf(p, history, settings.holidays, exit, results) }
    val story = remember(p.summary.realisedEvents, p.realised) { storyOf(p) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (story != null && ahead != null) item { StoryLineCard(story, p.lossRecovery.lifetimeNet, p.today, ahead.ranges, StoryView.AHEAD) }
        item { AheadView(ahead) }
        if (p.payoff != null) item {
            LinkRows(listOf(Link("Payoff chart and table", "Any price and day, and −20% to +20%", onClick = onPayoff)))
        }
    }
}

internal fun storyOf(p: PortfolioState): ResultStory? = ResultStory.of(p.summary.realisedEvents, p.realised)
