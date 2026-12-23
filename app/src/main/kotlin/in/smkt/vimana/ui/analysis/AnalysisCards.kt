package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.core.analysis.DerivativesSummary
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.core.signals.Levels
import `in`.smkt.vimana.ui.theme.NumberStyle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.analysis.Bias
import `in`.smkt.vimana.core.analysis.DailyAssessment
import `in`.smkt.vimana.core.analysis.TechnicalSnapshot
import `in`.smkt.vimana.core.analysis.Trend
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.news.NewsLabel
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.StatGrid
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

@Composable
internal fun OverviewCard(
    quotes: Map<String, QuoteEntity>, onOpenSettings: () -> Unit,
    connected: Boolean, refreshing: Boolean, onRefresh: () -> Unit,
) {
    val spot = quotes[MarketKeys.SPOT]
    val fut = MarketKeys.nearestFuture(quotes.values, LocalDate.now(IST)) { it.instrumentKey }
    SectionCard("Overview") {
        StatGrid(listOf(
            { m -> QuoteTile("HAL futures", fut, m) },
            { m -> QuoteTile("Nifty 50", quotes[MarketKeys.NIFTY_50], m) },
            { m -> QuoteTile("India VIX", quotes[MarketKeys.INDIA_VIX], m) },
            { m -> StatTile("Volume (spot)", spot?.volume?.let { IndianFormat.compact(it) }, m) },
        ))
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (connected) "Upstox connected" else "Delayed NSE data · add Upstox token for live",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            CardAction(onClick = onRefresh, enabled = !refreshing) { Text(if (refreshing) "Refreshing…" else "Refresh") }
        }
        if (quotes.isEmpty() && !connected) {
            Note("No market data yet. Tap Refresh for delayed NSE prices, or add your Upstox Analytics token in Settings for live data. Prices are never estimated.")
            CardAction(onClick = onOpenSettings) { Text("Open settings") }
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
internal fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun NotLoadedCard(missing: List<String>, refreshing: Boolean, onRefresh: () -> Unit) {
    VimanaCard {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Not loaded yet: " + missing.joinToString(", "), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            CardAction(onClick = onRefresh, enabled = !refreshing) { Text(if (refreshing) "Refreshing…" else "Refresh") }
        }
    }
}

/** Daily assessment and technicals in one card: the verdict and key numbers first, the reasoning on demand. */
@Composable
internal fun AssessmentCard(a: AnalysisState) {
    val x = a.assessment
    val t = a.snapshot
    var why by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    SectionCard("Assessment", trailing = t?.let { "${it.bars} sessions" }) {
        if (t == null) { Note("No daily price history stored yet."); return@SectionCard }
        if (x != null) Verdict(x) else Note("A daily verdict needs at least 30 sessions of price history.")
        KeyTechnicals(t)
        PivotStrip(a.pivots, a.pivotSession)
        if (more) MoreIndicators(t)
        if (why && x != null) Reasons(x)
        Row {
            if (x != null) CardAction(onClick = { why = !why }) { Text(if (why) "Hide reasons" else "Why") }
            CardAction(onClick = { more = !more }) { Text(if (more) "Fewer indicators" else "More indicators") }
        }
        Note("Rule-based reading of current indicators, not a forecast.")
    }
}

@Composable
private fun Verdict(x: DailyAssessment) {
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
private fun KeyTechnicals(t: TechnicalSnapshot) {
    ValueRow("Trend", when (t.trend) { Trend.UP -> "Up"; Trend.DOWN -> "Down"; Trend.SIDEWAYS -> "Sideways"; null -> null })
    ValueRow("RSI (14)", t.rsi14?.let { "%.1f".format(Locale.ROOT, it) + rsiNote(it) })
    val macd = t.macd; val signal = t.macdSignal
    ValueRow("MACD / signal", if (macd != null && signal != null) "${f2(macd)} / ${f2(signal)}" else null)
    ValueRow("Support / resistance", "${t.nearestSupport?.let(::f2) ?: "–"} / ${t.nearestResistance?.let(::f2) ?: "–"}")
}

@Composable
private fun MoreIndicators(t: TechnicalSnapshot) {
    ValueRow("EMA 20", t.ema20?.let(::f2))
    ValueRow("EMA 50", t.ema50?.let(::f2))
    ValueRow("SMA 200", t.sma200?.let(::f2))
    ValueRow("MACD histogram", t.macdHist?.let(::f2))
    ValueRow("Momentum (10-day ROC)", t.roc10?.let { IndianFormat.percent(it) })
    ValueRow("Volume vs 20-day avg", t.relativeVolume?.let { "%.2f×".format(Locale.ROOT, it) })
    ValueRow("RSI previous session", t.rsi14Prev?.let { "%.1f".format(Locale.ROOT, it) })
}

@Composable
private fun Reasons(x: DailyAssessment) {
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

private val EXPIRY_DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)

@Composable
internal fun DerivativesCard(a: AnalysisState, onExpiry: (LocalDate) -> Unit = {}, onTrack: (Prefill) -> Unit = {}) {
    val d = a.derivatives
    SectionCard("Futures & options", trailing = d?.let { "${it.expiry.format(EXPIRY_DAY)} expiry" }) {
        if (d == null) return@SectionCard
        // On its own line: beside the title a phone cut off the time.
        Text(stamp(d.stamp.source, d.stamp.asOf.toEpochMilli()), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ExpiryChips(a.expiries, a.expiry, onExpiry)
        FnoTiles(a, d)
        HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
        ValueRow("Highest put OI (support)", d.putOiSupport?.let { IndianFormat.price(it) })
        ValueRow("Highest call OI (resistance)", d.callOiResistance?.let { IndianFormat.price(it) })
        val callChg = d.totalCallOiChange; val putChg = d.totalPutOiChange
        ValueRow("OI change calls / puts", if (callChg != null && putChg != null)
            "${IndianFormat.compact(callChg)} / ${IndianFormat.compact(putChg)}" else null)
        ValueRow("Futures positioning", d.buildUp?.description)
        FuturesCards(a.quotes, a.chain?.lotSize, onTrack)
        a.chain?.let { ChainTable(it, onTrack) }
    }
}

/** Desk summary tiles for the expiry shown: its future and basis, put-call ratios, max pain, ATM volatility. */
@Composable
private fun FnoTiles(a: AnalysisState, d: DerivativesSummary) {
    val fut = a.quotes["${MarketKeys.UNDERLYING}:FUTURE:${d.expiry}"]
    val atm = a.chain?.let { c -> c.rows.minByOrNull { kotlin.math.abs(it.strike.value - c.underlyingPrice.value) }?.strike }
    StatGrid(listOf(
        { m -> StatTile("Future", fut?.let { IndianFormat.price(Paise(it.lastPaise)) }, m,
            d.basis?.let { "Basis ${IndianFormat.rupees(it, signed = true)} (${IndianFormat.percent(d.basisPct ?: 0.0)})" },
            signColor(d.basis?.value?.toDouble())) },
        { m -> StatTile("PCR (OI)", d.pcrOi?.let { "%.2f".format(Locale.ROOT, it) }, m, d.pcrVolume?.let { "Volume %.2f".format(Locale.ROOT, it) }) },
        { m -> StatTile("Max pain", d.maxPain?.let { IndianFormat.price(it) }, m) },
        { m -> StatTile("ATM IV", d.atmIv?.let { "%.1f%%".format(Locale.ROOT, it * 100) }, m, atm?.let { "Strike ${IndianFormat.price(it)}" }) },
    ))
}

@Composable
internal fun FundamentalsCard(a: AnalysisState) {
    SectionCard("Fundamentals") {
        if (a.fundamentals.isEmpty()) { Note("No verified fundamentals stored yet."); return@SectionCard }
        // Key ratios only here; quarterly and annual results are charted in Financials.
        a.fundamentals.filter { it.period == "Latest" }.groupBy { it.metric }.forEach { (metric, rows) ->
            val latest = rows.first()
            ValueRow("$metric (${latest.period})", "%,.2f".format(Locale.ROOT, latest.value) + latest.unit)
        }
        val src = a.fundamentals.maxBy { it.asOfMillis }
        Note("Source: ${src.source}, updated ${TIME.format(Instant.ofEpochMilli(src.asOfMillis))}.")
    }
}

@Composable
internal fun NewsCard(a: AnalysisState, onSave: (String, Boolean) -> Unit) {
    SectionCard("Material developments") {
        if (a.news.isEmpty()) { Note("No announcements stored yet."); return@SectionCard }
        if (a.newsLabels != null) Note("Sorted by Gemini from the headline only. Labels can be wrong and say nothing about the price.")
        a.news.forEach { n ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(n.title, style = MaterialTheme.typography.bodyMedium)
                a.newsLabels?.get(n.id)?.let { NewsTag(it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stamp(n.source, n.publishedAtMillis), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    CardAction(onClick = { onSave(n.id, !n.saved) }) { Text(if (n.saved) "Saved" else "Save") }
                }
            }
        }
    }
}

/** What the headline is about, from Gemini Decision; coloured when it looks like real company news. */
@Composable
private fun NewsTag(l: NewsLabel) {
    val color = if (l.important) LocalVimanaColors.current.info else LocalVimanaColors.current.neutral
    Pill(if (l.important) "${l.type.label} · important" else l.type.label, color, color.copy(alpha = NEWS_TAG_ALPHA))
}

@Composable
private fun Bullets(title: String, items: List<String>) {
    Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    items.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
}

/**
 * Floor pivots of HAL spot from the last completed session, as five tiles from S2 to R2 (supports in green, resistances
 * in red). Pivot = (high + low + close) / 3; R1 = 2 × pivot − low; S1 = 2 × pivot − high; R2/S2 = pivot ± (high − low).
 */
@Composable
internal fun PivotStrip(levels: Levels?, session: LocalDate?) {
    if (levels == null || session == null) return
    val v = LocalVimanaColors.current
    Text("Floor pivots · from the ${session.format(PIVOT_DAY)} session", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            Triple("S2", levels.s2, v.gain), Triple("S1", levels.s1, v.gain), Triple("Pivot", levels.pivot, MaterialTheme.colorScheme.onSurface),
            Triple("R1", levels.r1, v.loss), Triple("R2", levels.r2, v.loss),
        ).forEach { (name, price, color) ->
            val shown = "%,.0f".format(Locale.ROOT, price)
            Column(
                Modifier.weight(1f)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = PIVOT_TILE_ALPHA))
                    .border(1.dp, v.cardBorder, MaterialTheme.shapes.small)
                    .padding(vertical = 8.dp, horizontal = 2.dp)
                    .clearAndSetSemantics { contentDescription = "$name ${f2(price)}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(shown, style = MaterialTheme.typography.labelLarge.merge(NumberStyle), color = color, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp))
            }
        }
    }
}

private val PIVOT_DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM")
private const val PIVOT_TILE_ALPHA = 0.5f
private const val NEWS_TAG_ALPHA = 0.12f
