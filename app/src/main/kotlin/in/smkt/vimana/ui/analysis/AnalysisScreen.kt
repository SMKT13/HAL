package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.analysis.Bias
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.core.analysis.Trend
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.AnalysisViewModel
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)
private fun stamp(source: String, millis: Long) = "$source · ${TIME.format(Instant.ofEpochMilli(millis))}"
private fun f2(x: Double) = "%,.2f".format(x)

@Composable
fun AnalysisScreen(factory: ViewModelProvider.Factory, onOpenSettings: () -> Unit) {
    val vm: AnalysisViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val style by vm.style.collectAsStateWithLifecycle()
    val s = state
    if (s !is Loadable.Ready) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val a = s.value
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val connected by vm.connected.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val marketStatus by vm.marketStatus.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { MarketOverview(a.quotes, onOpenSettings, connected, refreshing, vm::refresh, live, marketStatus) }
        item { ChartCard(a, style, onRange = { vm.range.value = it }, onStyle = { vm.style.value = it }) }
        item { AssessmentCard(a) }
        item { TechnicalsCard(a) }
        item { DerivativesCard(a) }
        item { FundamentalsCard(a) }
        item { NewsCard(a, vm::setSaved) }
    }
}

@Composable
private fun MarketOverview(
    quotes: Map<String, QuoteEntity>, onOpenSettings: () -> Unit,
    connected: Boolean, refreshing: Boolean, onRefresh: () -> Unit,
    live: `in`.smkt.vimana.data.upstox.LiveFeed.Status,
    feedMarketStatus: String?,
) {
    val spot = quotes[MarketKeys.SPOT]
    val fut = MarketKeys.nearestFuture(quotes.values, java.time.LocalDate.now(`in`.smkt.vimana.data.IST)) { it.instrumentKey }
    val newest = quotes.values.maxByOrNull { it.asOfMillis }
    val stale = newest != null && Duration.between(Instant.ofEpochMilli(newest.asOfMillis), Instant.now()) > Duration.ofMinutes(20)
    SectionCard("Market overview", trailing = newest?.let { stamp(it.source, it.asOfMillis) + if (stale) " · stale" else "" }) {
        ValueRow("Market (NSE)", feedMarketStatus?.let { `in`.smkt.vimana.core.market.MarketClock.fromFeed(it) + " · exchange feed" }
            ?: (`in`.smkt.vimana.core.market.MarketClock.session(java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Kolkata"))).label + " · by clock, holidays not known"))
        QuoteRow("HAL spot", spot)
        QuoteRow("HAL futures", fut)
        QuoteRow("Nifty 50", quotes[MarketKeys.NIFTY_50])
        QuoteRow("India VIX", quotes[MarketKeys.INDIA_VIX])
        ValueRow("Volume (spot)", spot?.volume?.let { IndianFormat.compact(it) })
        if (connected) {
            val (text, color) = when (live.state) {
                `in`.smkt.vimana.data.upstox.LiveFeed.State.LIVE -> "● Live prices streaming" to MaterialTheme.colorScheme.primary
                `in`.smkt.vimana.data.upstox.LiveFeed.State.CONNECTING -> "Connecting live feed…" to MaterialTheme.colorScheme.onSurfaceVariant
                `in`.smkt.vimana.data.upstox.LiveFeed.State.WAITING -> "Live feed: ${live.message ?: "waiting"}" to MaterialTheme.colorScheme.onSurfaceVariant
                `in`.smkt.vimana.data.upstox.LiveFeed.State.ERROR -> "Live feed stopped: ${live.message ?: "error"}" to MaterialTheme.colorScheme.error
                `in`.smkt.vimana.data.upstox.LiveFeed.State.OFF -> null to MaterialTheme.colorScheme.onSurfaceVariant
            }
            text?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = color) }
        }
        run {
            if (refreshing) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = onRefresh, enabled = !refreshing) { Text(if (refreshing) "Refreshing…" else "Refresh") }
        }
        if (quotes.isEmpty() && !connected) {
            Note("No market data yet. Tap Refresh for delayed NSE prices, or add your Upstox Analytics token in Settings for live data. Prices are never estimated.")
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
    val text = IndianFormat.price(last) + if (change != null && pct != null)
        "  ${if (change.value > 0) "+" else ""}${IndianFormat.price(change)} (${IndianFormat.percent(pct)})" else ""
    ValueRow(label, text, pnlColor(change))
}

@Composable
private fun ChartCard(a: AnalysisState, style: ChartStyle, onRange: (ChartRange) -> Unit, onStyle: (ChartStyle) -> Unit) {
    SectionCard("HAL price", trailing = a.chartSource?.let { stamp(it.source, it.fetchedAtMillis) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChartRange.entries.forEach { r -> FilterChip(a.range == r, { onRange(r) }, label = { Text(r.label) }) }
        }
        if (a.chart.isEmpty) {
            Note("No ${a.range.label} price history stored yet.")
        } else {
            val c = a.chart.candles
            PriceChart(
                a.chart, style,
                "HAL ${a.range.label} chart, ${c.size} bars. Last ${f2(c.last().close)}, high ${f2(c.maxOf { it.high })}, low ${f2(c.minOf { it.low })}.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Legend("EMA 20", Ema20Color); Legend("EMA 50", Ema50Color); Legend("SMA 200", Sma200Color)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(style == ChartStyle.CANDLE, { onStyle(ChartStyle.CANDLE) }, label = { Text("Candles") })
            FilterChip(style == ChartStyle.LINE, { onStyle(ChartStyle.LINE) }, label = { Text("Line") })
        }
    }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun AssessmentCard(a: AnalysisState) {
    val x = a.assessment
    SectionCard("Daily assessment", trailing = a.snapshot?.let { "${it.bars} sessions" }) {
        if (x == null) { Note("Needs at least 30 daily sessions of price history."); return@SectionCard }
        val colors = LocalVimanaColors.current
        val (label, color) = when (x.bias) {
            Bias.BULLISH -> "Bullish" to colors.gain
            Bias.BEARISH -> "Bearish" to colors.loss
            Bias.NEUTRAL -> "Neutral" to colors.neutral
        }
        Text(label, style = MaterialTheme.typography.headlineSmall, color = color, fontWeight = FontWeight.SemiBold)
        Bullets("Observed", x.facts)
        Bullets("Interpretation", x.interpretations)
        if (x.changes.isNotEmpty()) Bullets("Changed since previous session", x.changes)
        Bullets("Key risks", x.risks)
        Note("Rule-based reading of current indicators, not a forecast.")
    }
}

@Composable
private fun TechnicalsCard(a: AnalysisState) {
    val t = a.snapshot
    var expanded by rememberSaveable { mutableStateOf(false) }
    SectionCard("Technicals") {
        if (t == null) { Note("No daily price history stored yet."); return@SectionCard }
        ValueRow("Trend", when (t.trend) { Trend.UP -> "Up"; Trend.DOWN -> "Down"; Trend.SIDEWAYS -> "Sideways"; null -> null })
        ValueRow("RSI (14)", t.rsi14?.let { "%.1f".format(it) + rsiNote(it) })
        val macd = t.macd; val signal = t.macdSignal
        ValueRow("MACD / signal", if (macd != null && signal != null) "${f2(macd)} / ${f2(signal)}" else null)
        ValueRow("Support / resistance", "${t.nearestSupport?.let(::f2) ?: "–"} / ${t.nearestResistance?.let(::f2) ?: "–"}")
        if (expanded) {
            ValueRow("EMA 20", t.ema20?.let(::f2))
            ValueRow("EMA 50", t.ema50?.let(::f2))
            ValueRow("SMA 200", t.sma200?.let(::f2))
            ValueRow("MACD histogram", t.macdHist?.let(::f2))
            ValueRow("Momentum (10-day ROC)", t.roc10?.let { IndianFormat.percent(it) })
            ValueRow("Volume vs 20-day avg", t.relativeVolume?.let { "%.2f×".format(it) })
            ValueRow("RSI previous session", t.rsi14Prev?.let { "%.1f".format(it) })
        }
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Less" else "More") }
    }
}

private fun rsiNote(r: Double) = when {
    r >= 70 -> " · overbought"
    r <= 30 -> " · oversold"
    else -> ""
}

@Composable
private fun DerivativesCard(a: AnalysisState) {
    val d = a.derivatives
    SectionCard("Futures & options", trailing = d?.let { "Expiry ${it.expiry} · ${stamp(it.stamp.source, it.stamp.asOf.toEpochMilli())}" }) {
        if (d == null) { Note("No option-chain data stored yet."); return@SectionCard }
        ValueRow("Futures basis", d.basis?.let { "${IndianFormat.price(it)} (${IndianFormat.percent(d.basisPct ?: 0.0)})" })
        ValueRow("Put-call ratio (OI)", d.pcrOi?.let { "%.2f".format(it) })
        ValueRow("Put-call ratio (volume)", d.pcrVolume?.let { "%.2f".format(it) })
        ValueRow("ATM implied volatility", d.atmIv?.let { "%.1f%%".format(it * 100) })
        ValueRow("Highest put OI (support)", d.putOiSupport?.let { IndianFormat.price(it) })
        ValueRow("Highest call OI (resistance)", d.callOiResistance?.let { IndianFormat.price(it) })
        ValueRow("Max pain", d.maxPain?.let { IndianFormat.price(it) })
        val callChg = d.totalCallOiChange; val putChg = d.totalPutOiChange
        ValueRow("OI change calls / puts", if (callChg != null && putChg != null)
            "${IndianFormat.compact(callChg)} / ${IndianFormat.compact(putChg)}" else null)
        ValueRow("Futures positioning", d.buildUp?.description)
        a.chain?.let { OptionChainTable(it) }
    }
}

@Composable
private fun OptionChainTable(chain: `in`.smkt.vimana.core.market.OptionChain) {
    var show by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { show = !show }) { Text(if (show) "Hide option chain" else "Show option chain") }
    if (!show) return
    val near = chain.rows.sortedBy { kotlin.math.abs(it.strike.value - chain.underlyingPrice.value) }.take(11).sortedBy { it.strike.value }
    Row(Modifier.fillMaxWidth()) {
        listOf("Call OI", "Call LTP", "Strike", "Put LTP", "Put OI").forEach {
            Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    near.forEach { r ->
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            listOf(
                r.callOi?.let(IndianFormat::compact), r.callLtp?.let(IndianFormat::price), IndianFormat.price(r.strike),
                r.putLtp?.let(IndianFormat::price), r.putOi?.let(IndianFormat::compact),
            ).forEach { Text(it ?: "–", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun FundamentalsCard(a: AnalysisState) {
    SectionCard("Fundamentals") {
        if (a.fundamentals.isEmpty()) { Note("No verified fundamentals stored yet."); return@SectionCard }
        a.fundamentals.groupBy { it.metric }.forEach { (metric, rows) ->
            val latest = rows.first()
            ValueRow("$metric (${latest.period})", "%,.2f".format(latest.value) + latest.unit)
        }
        val src = a.fundamentals.maxBy { it.asOfMillis }
        Note("Source: ${src.source}, updated ${TIME.format(Instant.ofEpochMilli(src.asOfMillis))}.")
    }
}

@Composable
private fun NewsCard(a: AnalysisState, onSave: (String, Boolean) -> Unit) {
    SectionCard("Material developments") {
        if (a.news.isEmpty()) { Note("No announcements stored yet."); return@SectionCard }
        a.news.forEach { n ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(n.title, style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stamp(n.source, n.publishedAtMillis), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onSave(n.id, !n.saved) }) { Text(if (n.saved) "Saved" else "Save") }
                }
            }
        }
    }
}

@Composable
private fun Bullets(title: String, items: List<String>) {
    Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    items.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
