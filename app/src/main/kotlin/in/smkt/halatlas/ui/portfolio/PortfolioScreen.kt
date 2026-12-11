package `in`.smkt.halatlas.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.halatlas.core.accounting.PortfolioSummary
import `in`.smkt.halatlas.ui.Loadable
import `in`.smkt.halatlas.ui.PortfolioViewModel
import `in`.smkt.halatlas.ui.common.EmptyState
import `in`.smkt.halatlas.ui.common.MoneyRow
import `in`.smkt.halatlas.ui.common.SectionCard

@Composable
fun PortfolioScreen(factory: ViewModelProvider.Factory) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.summary.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            when (val s = state) {
                Loadable.Loading -> SectionCard("Portfolio") { CircularProgressIndicator() }
                is Loadable.Ready -> Summary(s.value)
            }
        }
    }
}

@Composable
private fun Summary(s: PortfolioSummary) {
    SectionCard("Summary") {
        if (s.valuations.isEmpty() && s.lifetimeRealised.value == 0L) {
            EmptyState("No positions yet", "Transactions you record or import will appear here, with P&L from the accounting engine.")
            return@SectionCard
        }
        MoneyRow("Open P&L", s.openPnl)
        MoneyRow("Today's P&L", s.todayPnl)
        MoneyRow("Lifetime realised", s.lifetimeRealised)
        MoneyRow("Lifetime net", s.lifetimeNet)
        MoneyRow("Invested premium", s.investedPremium, signed = false)
        if (s.unpricedInstruments.isNotEmpty()) {
            Text("No current price for ${s.unpricedInstruments.size} position(s); open P&L is unavailable until prices arrive.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
