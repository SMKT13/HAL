package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.theme.NumberStyle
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
import `in`.smkt.vimana.ui.common.VimanaCard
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
    if (s !is Loadable.Ready) { LoadingSkeleton(); return }
    val a = s.value
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val connected by vm.connected.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val marketStatus by vm.marketStatus.collectAsStateWithLifecycle()
    val myPnl by vm.todayPnl.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Hero(a, style, live, connected, marketStatus, onRange = { vm.range.value = it }, onStyle = { vm.style.value = it }, myPnl = myPnl) }
        item { OverviewCard(a.quotes, onOpenSettings, connected, refreshing, vm::refresh) }
        item { AssessmentCard(a) }
        if (a.derivatives != null) item { DerivativesCard(a) }
        if (a.fundamentals.isNotEmpty()) item { FundamentalsCard(a) }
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

/** "Your P&L today" from the accounting engine; nothing when there are no positions or it is unknown. */
@Composable
private fun MyPnlChip(p: Paise?) {
    if (p == null) return
    val colors = LocalVimanaColors.current
    Pill("Your P&L today " + IndianFormat.rupees(p, showPaise = false, signed = true),
        if (p.value >= 0) colors.gain else colors.loss, if (p.value >= 0) colors.gainSoft else colors.lossSoft)
}

private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(IST)
private val DAY_TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(IST)

/** Big price, day change, interactive chart and range selector: the first thing on screen. */
@Composable
private fun Hero(
    a: AnalysisState, style: ChartStyle,
    live: `in`.smkt.vimana.data.upstox.LiveFeed.Status, connected: Boolean, feedMarketStatus: String?,
    onRange: (ChartRange) -> Unit, onStyle: (ChartStyle) -> Unit,
    myPnl: Paise? = null,
) {
    val colors = LocalVimanaColors.current
    val spot = a.quotes[MarketKeys.SPOT]
    var scrub by remember(a.range, a.chart.candles.size) { mutableStateOf<Int?>(null) }
    var averages by rememberSaveable { mutableStateOf(true) }
    val candles = a.chart.candles
    val scrubbed = scrub?.let { candles.getOrNull(it) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Hindustan Aeronautics", style = MaterialTheme.typography.titleMedium)
                Text("HAL · NSE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val session = feedMarketStatus?.let { `in`.smkt.vimana.core.market.MarketClock.fromFeed(it) }
                ?: `in`.smkt.vimana.core.market.MarketClock.session(java.time.ZonedDateTime.now(IST)).label
            val open = session.startsWith("Open", ignoreCase = true)
            Pill(
                (if (connected && live.state == `in`.smkt.vimana.data.upstox.LiveFeed.State.LIVE) "● Live · " else "") + session,
                if (open) colors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                if (open) colors.gainSoft else MaterialTheme.colorScheme.surfaceContainerHigh,
                Modifier.semantics { contentDescription = "Market " + session + if (feedMarketStatus == null) ", estimated from clock, holidays not known" else "" },
            )
        }

        // Price line: the scrubbed bar while touching, otherwise the latest spot quote.
        val priceText: String?
        val changeText: String?
        val changeValue: Double?
        val caption: String
        if (scrubbed != null) {
            val first = candles.first().close
            priceText = "₹" + "%,.2f".format(scrubbed.close)
            changeValue = scrubbed.close - first
            changeText = signed(changeValue) + " (" + IndianFormat.percent(changeValue / first * 100) + ")"
            caption = (if (a.range.interval == "1d") DAY else DAY_TIME).format(scrubbed.time) + " · vs start of ${a.range.label}"
        } else if (spot != null) {
            val last = spot.lastPaise / 100.0
            val prev = spot.previousClosePaise?.let { it / 100.0 }
            priceText = "₹" + IndianFormat.price(Paise(spot.lastPaise))
            changeValue = prev?.let { last - it }
            changeText = if (prev != null && prev != 0.0) signed(last - prev) + " (" + IndianFormat.percent((last - prev) / prev * 100) + ")" else null
            val stale = Duration.between(Instant.ofEpochMilli(spot.asOfMillis), Instant.now()) > Duration.ofMinutes(20)
            caption = (if (changeText != null) "Today · " else "") + stamp(spot.source, spot.asOfMillis) + if (stale) " · stale" else ""
        } else {
            priceText = null; changeText = null; changeValue = null; caption = "No price yet. Tap Refresh below."
        }
        Text(priceText ?: "Price unavailable", style = if (priceText != null) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall,
            color = if (priceText != null) MaterialTheme.colorScheme.onSurface else colors.stale)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            changeText?.let { Text(it, style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = signColor(changeValue)) }
            Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MyPnlChip(myPnl)

        Spacer(Modifier.height(4.dp))
        if (a.chart.isEmpty) {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                Note("No ${a.range.label} price history stored yet.")
            }
        } else {
            PriceChart(
                a.chart, style,
                "HAL ${a.range.label} chart, ${candles.size} bars. Last ${f2(candles.last().close)}, high ${f2(candles.maxOf { it.high })}, low ${f2(candles.minOf { it.low })}.",
                showAverages = averages, scrubIndex = scrub, onScrub = { scrub = it },
            )
        }
        RangeTabs(a.range, onRange)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallToggle(if (style == ChartStyle.LINE) "Show candles" else "Show line", selected = false) {
                onStyle(if (style == ChartStyle.LINE) ChartStyle.CANDLE else ChartStyle.LINE)
            }
            SmallToggle("Averages", selected = averages) { averages = !averages }
            Spacer(Modifier.weight(1f))
            a.chartSource?.let { Text(it.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (averages && !a.chart.isEmpty) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Legend("EMA 20", Ema20Color); Legend("EMA 50", Ema50Color); Legend("SMA 200", Sma200Color)
            }
        }
    }
}

private fun signed(x: Double) = (if (x > 0) "+" else if (x < 0) "−" else "") + "₹" + "%,.2f".format(kotlin.math.abs(x))

@Composable
private fun RangeTabs(selected: ChartRange, onRange: (ChartRange) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        ChartRange.entries.forEach { r ->
            val on = r == selected
            Text(
                r.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab, onClick = { onRange(r) })
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun SmallToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelMedium,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun OverviewCard(
    quotes: Map<String, QuoteEntity>, onOpenSettings: () -> Unit,
    connected: Boolean, refreshing: Boolean, onRefresh: () -> Unit,
) {
    val spot = quotes[MarketKeys.SPOT]
    val fut = MarketKeys.nearestFuture(quotes.values, java.time.LocalDate.now(IST)) { it.instrumentKey }
    SectionCard("Overview") {
        StatGrid(listOf(
            { m -> QuoteTile("HAL futures", fut, m) },
            { m -> QuoteTile("Nifty 50", quotes[MarketKeys.NIFTY_50], m) },
            { m -> QuoteTile("India VIX", quotes[MarketKeys.INDIA_VIX], m) },
            { m -> StatTile("Volume (spot)", spot?.volume?.let { IndianFormat.compact(it) }, m) },
        ))
        if (refreshing) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (connected) "Upstox connected" else "Delayed NSE data · add Upstox token for live",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh, enabled = !refreshing) { Text(if (refreshing) "Refreshing…" else "Refresh") }
        }
        if (quotes.isEmpty() && !connected) {
            Note("No market data yet. Tap Refresh for delayed NSE prices, or add your Upstox Analytics token in Settings for live data. Prices are never estimated.")
            TextButton(onClick = onOpenSettings) { Text("Open settings") }
        }
    }
}

@Composable
private fun QuoteTile(label: String, q: QuoteEntity?, modifier: Modifier) {
    if (q == null) { StatTile(label, null, modifier); return }
    val pct = q.previousClosePaise?.takeIf { it != 0L }?.let { (q.lastPaise - it) * 100.0 / it }
    StatTile(label, IndianFormat.price(Paise(q.lastPaise)), modifier, pct?.let { IndianFormat.percent(it) }, signColor(pct))
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun NotLoadedCard(missing: List<String>, refreshing: Boolean, onRefresh: () -> Unit) {
    VimanaCard {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Not loaded yet: " + missing.joinToString(", "), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh, enabled = !refreshing) { Text(if (refreshing) "Refreshing…" else "Refresh") }
        }
    }
}

/** Daily assessment and technicals in one card: the verdict and key numbers first, the reasoning on demand. */
@Composable
private fun AssessmentCard(a: AnalysisState) {
    val x = a.assessment
    val t = a.snapshot
    var why by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    SectionCard("Assessment", trailing = t?.let { "${it.bars} sessions" }) {
        if (t == null) { Note("No daily price history stored yet."); return@SectionCard }
        if (x != null) Verdict(x) else Note("A daily verdict needs at least 30 sessions of price history.")
        KeyTechnicals(t)
        if (more) MoreIndicators(t)
        if (why && x != null) Reasons(x)
        Row {
            if (x != null) TextButton(onClick = { why = !why }) { Text(if (why) "Hide reasons" else "Why") }
            TextButton(onClick = { more = !more }) { Text(if (more) "Fewer indicators" else "More indicators") }
        }
        Note("Rule-based reading of current indicators, not a forecast.")
    }
}

@Composable
private fun Verdict(x: `in`.smkt.vimana.core.analysis.DailyAssessment) {
    val colors = LocalVimanaColors.current
    val (label, fg, bg) = when (x.bias) {
        Bias.BULLISH -> Triple("Bullish", colors.gain, colors.gainSoft)
        Bias.BEARISH -> Triple("Bearish", colors.loss, colors.lossSoft)
        Bias.NEUTRAL -> Triple("Neutral", colors.neutral, MaterialTheme.colorScheme.surfaceContainerHigh)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill(label, fg, bg)
        x.interpretations.firstOrNull()?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)) }
    }
}

@Composable
private fun KeyTechnicals(t: `in`.smkt.vimana.core.analysis.TechnicalSnapshot) {
    ValueRow("Trend", when (t.trend) { Trend.UP -> "Up"; Trend.DOWN -> "Down"; Trend.SIDEWAYS -> "Sideways"; null -> null })
    ValueRow("RSI (14)", t.rsi14?.let { "%.1f".format(it) + rsiNote(it) })
    val macd = t.macd; val signal = t.macdSignal
    ValueRow("MACD / signal", if (macd != null && signal != null) "${f2(macd)} / ${f2(signal)}" else null)
    ValueRow("Support / resistance", "${t.nearestSupport?.let(::f2) ?: "–"} / ${t.nearestResistance?.let(::f2) ?: "–"}")
}

@Composable
private fun MoreIndicators(t: `in`.smkt.vimana.core.analysis.TechnicalSnapshot) {
    ValueRow("EMA 20", t.ema20?.let(::f2))
    ValueRow("EMA 50", t.ema50?.let(::f2))
    ValueRow("SMA 200", t.sma200?.let(::f2))
    ValueRow("MACD histogram", t.macdHist?.let(::f2))
    ValueRow("Momentum (10-day ROC)", t.roc10?.let { IndianFormat.percent(it) })
    ValueRow("Volume vs 20-day avg", t.relativeVolume?.let { "%.2f×".format(it) })
    ValueRow("RSI previous session", t.rsi14Prev?.let { "%.1f".format(it) })
}

@Composable
private fun Reasons(x: `in`.smkt.vimana.core.analysis.DailyAssessment) {
    Bullets("Observed", x.facts)
    Bullets("Interpretation", x.interpretations)
    if (x.changes.isNotEmpty()) Bullets("Changed since previous session", x.changes)
    Bullets("Key risks", x.risks)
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
        if (d == null) return@SectionCard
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
