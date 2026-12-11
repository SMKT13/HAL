package `in`.smkt.halatlas.ui.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.halatlas.core.market.MarketKeys
import `in`.smkt.halatlas.core.money.IndianFormat
import `in`.smkt.halatlas.core.money.Paise
import `in`.smkt.halatlas.data.IST
import `in`.smkt.halatlas.data.db.QuoteEntity
import `in`.smkt.halatlas.ui.AnalysisViewModel
import `in`.smkt.halatlas.ui.Loadable
import `in`.smkt.halatlas.ui.common.SectionCard
import `in`.smkt.halatlas.ui.common.ValueRow
import `in`.smkt.halatlas.ui.common.pnlColor
import java.time.Instant
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)

@Composable
fun AnalysisScreen(factory: ViewModelProvider.Factory, onOpenSettings: () -> Unit) {
    val vm: AnalysisViewModel = viewModel(factory = factory)
    val state by vm.quotes.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            when (val s = state) {
                Loadable.Loading -> SectionCard("Market overview") { CircularProgressIndicator() }
                is Loadable.Ready -> MarketOverview(s.value, onOpenSettings)
            }
        }
    }
}

@Composable
private fun MarketOverview(quotes: Map<String, QuoteEntity>, onOpenSettings: () -> Unit) {
    val spot = quotes[MarketKeys.SPOT]
    val fut = quotes.values.filter { MarketKeys.isHalFuture(it.instrumentKey) }.minByOrNull { it.instrumentKey }
    val newest = quotes.values.maxByOrNull { it.asOfMillis }
    SectionCard(
        "Market overview",
        trailing = newest?.let { "${it.source} · ${TIME.format(Instant.ofEpochMilli(it.asOfMillis))}" },
    ) {
        QuoteRow("HAL spot", spot)
        QuoteRow("HAL futures", fut)
        QuoteRow("Nifty 50", quotes[MarketKeys.NIFTY_50])
        QuoteRow("India VIX", quotes[MarketKeys.INDIA_VIX])
        ValueRow("Volume (spot)", spot?.volume?.let { IndianFormat.compact(it) })
        if (quotes.isEmpty()) {
            Text(
                "No market data has been received. Prices are never estimated: connect a data source to see live values.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onOpenSettings) { Text("Open settings") }
        }
    }
}

@Composable
private fun QuoteRow(label: String, q: QuoteEntity?) {
    if (q == null) { ValueRow(label, null); return }
    val last = Paise(q.lastPaise)
    val change = q.previousClosePaise?.let { last - Paise(it) }
    val pct = q.previousClosePaise?.takeIf { it != 0L }?.let { (q.lastPaise - it) * 100.0 / it }
    val text = IndianFormat.price(last) + (if (change != null && pct != null) "  ${IndianFormat.price(change).let { if (change.value > 0) "+$it" else it }} (${IndianFormat.percent(pct)})" else "")
    ValueRow(label, text, pnlColor(change))
}
