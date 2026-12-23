package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Bound
import `in`.smkt.vimana.core.risk.PayoffCurve
import `in`.smkt.vimana.core.risk.lossLeftAfter
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.MISSING
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.StatTile
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import kotlin.math.roundToLong

/** Payoff of all open HAL legs together, with what-if sliders for price and days ahead. Read only. */
@Composable
fun PayoffScreen(factory: ViewModelProvider.Factory) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    when (val s = state) {
        Loadable.Loading -> LoadingSkeleton()
        is Loadable.Ready -> {
            val c = s.value.payoff
            if (c == null) {
                EmptyState("Nothing to chart", "The payoff appears when you hold an open HAL position and a HAL price is stored.")
            } else {
                PayoffContent(c, s.value.lossRecovery.remainingRealised, s.value.underlyingLabel)
            }
        }
    }
}

@Composable
internal fun PayoffContent(c: PayoffCurve, remaining: Paise, underlyingLabel: String?) {
    var movePct by rememberSaveable { mutableFloatStateOf(0f) }
    var days by rememberSaveable { mutableFloatStateOf(0f) }
    // Without an estimate (an option has no price) only the exact expiry payoff can be shown.
    val daysAhead = if (c.estimateAvailable) days.roundToLong().coerceIn(0, c.daysToExpiry) else c.daysToExpiry
    val price = Paise.ofRupees(c.current.rupees * (PCT + movePct) / PCT)
    val points = remember(c, daysAhead) { c.points(daysAhead) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SummaryRow(c) }
        item { ChartCard(c, points, price, daysAhead, underlyingLabel) }
        item {
            WhatIfCard(c, price, movePct, daysAhead, remaining,
                onMove = { movePct = (it * 2).roundToLong() / 2f }, onDays = { days = it })
        }
        item { StressStrip(c, daysAhead) }
        item {
            val notes = buildList {
                add("At expiry is the exact settlement payoff. Before expiry is a Black-76 estimate with each option's current implied volatility held fixed.")
                if (!c.estimateAvailable) add(
                    "Showing expiry only: an option has no market price, so values before expiry cannot be estimated. " +
                        "Refresh on Market.",
                )
                if (c.mixedExpiries) {
                    add("Your legs expire on different dates. The expiry line assumes one settlement price for all; the days slider " +
                        "settles the legs that have expired and keeps the estimated value of the later ones.")
                }
                add("P&L is before charges. Loss left takes off the charges already paid to open, not closing charges. " +
                    "Analysis only; nothing is traded.")
            }
            notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SummaryRow(c: PayoffCurve) {
    val colors = LocalVimanaColors.current
    VimanaCard {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Max profit", bound(c.maxProfit), Modifier.weight(1f), subColor = colors.gain)
            StatTile("Max loss", bound(c.maxLoss), Modifier.weight(1f))
            StatTile("Breakeven", c.breakEvens.takeIf { it.isNotEmpty() }?.joinToString(" · ") { IndianFormat.price(it) } ?: "None",
                Modifier.weight(1f))
        }
    }
}

@Composable
private fun ChartCard(c: PayoffCurve, pts: List<PayoffCurve.Point>, marker: Paise, daysAhead: Long, label: String?) {
    val colors = LocalVimanaColors.current
    val line = MaterialTheme.colorScheme.onSurface
    val est = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outline
    val ys = pts.flatMap { listOfNotNull(it.expiry.value, it.onDay?.value) } + 0L
    val lo = ys.min().toDouble()
    val hi = ys.max().toDouble()
    val span = (hi - lo).takeIf { it > 0 } ?: 1.0
    val x0 = pts.first().price.value.toDouble()
    val xSpan = (pts.last().price.value - x0).coerceAtLeast(1.0)
    val desc = "Payoff chart. Breakeven ${c.breakEvens.joinToString { IndianFormat.price(it) }.ifEmpty { "none" }}. " +
        "At ${IndianFormat.price(marker)}: at expiry ${IndianFormat.rupees(c.atExpiry(marker), showPaise = false, signed = true)}."
    SectionCard("Payoff", trailing = label?.let { "$it ${IndianFormat.price(c.current)}" }) {
        Canvas(Modifier.fillMaxWidth().height(CHART_H).clip(MaterialTheme.shapes.small).semantics { contentDescription = desc }) {
            fun x(p: Long) = ((p - x0) / xSpan * size.width).toFloat()
            fun y(v: Long) = ((hi - v) / span * size.height).toFloat()
            val zero = y(0)
            drawRect(colors.gainSoft, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, zero))
            drawRect(colors.lossSoft, Offset(0f, zero), androidx.compose.ui.geometry.Size(size.width, size.height - zero))
            drawLine(grid, Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx())
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            drawLine(colors.warning, Offset(x(c.current.value), 0f), Offset(x(c.current.value), size.height), 1.5.dp.toPx(), pathEffect = dash)
            drawLine(line.copy(alpha = 0.6f), Offset(x(marker.value), 0f), Offset(x(marker.value), size.height), 1.dp.toPx())
            if (daysAhead < c.daysToExpiry && pts.all { it.onDay != null }) {
                val p = Path()
                pts.forEachIndexed { i, pt -> val px = x(pt.price.value); val py = y(pt.onDay!!.value); if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
                drawPath(p, est, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
            }
            val e = Path()
            pts.forEachIndexed { i, pt -> val px = x(pt.price.value); val py = y(pt.expiry.value); if (i == 0) e.moveTo(px, py) else e.lineTo(px, py) }
            drawPath(e, line, style = Stroke(2.5.dp.toPx()))
            c.breakEvens.filter { it.value.toDouble() in x0..(x0 + xSpan) }.forEach { b -> drawCircle(line, 4.dp.toPx(), Offset(x(b.value), zero)) }
        }
        Row {
            Text(IndianFormat.price(pts.first().price), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("− 20%   HAL price   + 20%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text(IndianFormat.price(pts.last().price), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend("At expiry", line)
            if (daysAhead < c.daysToExpiry && c.estimateAvailable) Legend(if (daysAhead == 0L) "Today" else "In $daysAhead days", est)
            Legend("Now", colors.warning)
        }
    }
}

@Composable
private fun Legend(text: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("■ $text", style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Suppress("LongParameterList")
@Composable
private fun WhatIfCard(
    c: PayoffCurve, price: Paise, movePct: Float, daysAhead: Long, remaining: Paise,
    onMove: (Float) -> Unit, onDays: (Float) -> Unit,
) {
    val pnl = c.on(price, daysAhead)
    SectionCard("What if HAL is at…") {
        SliderRow("Price", "${IndianFormat.price(price)} (${IndianFormat.percent(movePct.toDouble(), 1)})")
        Slider(value = movePct, onValueChange = onMove, valueRange = -PayoffCurve.BAND.toFloat()..PayoffCurve.BAND.toFloat(),
            modifier = Modifier.semantics { contentDescription = "Price change"; stateDescription = IndianFormat.percent(movePct.toDouble(), 1) })
        if (c.daysToExpiry > 0 && c.estimateAvailable) {
            SliderRow("Days from today", if (daysAhead >= c.daysToExpiry) "Expiry ($daysAhead)" else "$daysAhead of ${c.daysToExpiry}")
            Slider(value = daysAhead.toFloat(), onValueChange = onDays, valueRange = 0f..c.daysToExpiry.toFloat(),
                steps = (c.daysToExpiry - 1).toInt().coerceAtLeast(0),
                modifier = Modifier.semantics { contentDescription = "Days from today"; stateDescription = "$daysAhead days" })
        }
        LabelValue(
            label = { Text("P&L then, before charges", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            value = {
                Text(pnl?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: MISSING,
                    style = MaterialTheme.typography.titleLarge.merge(NumberStyle), fontWeight = FontWeight.Bold, color = pnlColor(pnl))
            },
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        )
        if (pnl != null && remaining.value > 0) {
            Text("If you closed everything then, loss left would be " +
                "${IndianFormat.rupees(lossLeftAfter(remaining, pnl, c.openCharges), showPaise = false)} before closing charges " +
                "(now ${IndianFormat.rupees(remaining, showPaise = false)}).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SliderRow(label: String, value: String) {
    LabelValue(
        label = { Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        value = { Text(value, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), fontWeight = FontWeight.SemiBold) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** P&L for small moves on the chosen day, as tiles. */
@Composable
private fun StressStrip(c: PayoffCurve, daysAhead: Long) {
    val colors = LocalVimanaColors.current
    val day = if (daysAhead >= c.daysToExpiry) "at expiry" else if (daysAhead == 0L) "today" else "in $daysAhead days"
    Text("If HAL moves from here, P&L $day", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        STRIP.forEach { m ->
            val v = c.on(Paise.ofRupees(c.current.rupees * (PCT + m) / PCT), daysAhead)
            val good = (v?.value ?: 0) >= 0
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(if (v == null) MaterialTheme.colorScheme.surfaceContainerHigh
                else if (good) colors.gainSoft else colors.lossSoft).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            ) {
                Text((if (m > 0) "+" else "−") + "${kotlin.math.abs(m)}%", style = MaterialTheme.typography.labelSmall)
                Text(v?.let { compact(it) } ?: MISSING, style = MaterialTheme.typography.labelLarge.merge(NumberStyle), fontWeight = FontWeight.SemiBold,
                    color = if (v == null) MaterialTheme.colorScheme.onSurfaceVariant else if (good) colors.gain else colors.loss)
            }
        }
    }
}

private const val PCT = 100.0
private val CHART_H = 220.dp
private val STRIP = listOf(-5, -2, 2, 5)

/** Small card on Positions and Risk that opens the payoff screen. */
@Composable
internal fun PayoffLinkCard(c: PayoffCurve, gap: `in`.smkt.vimana.core.risk.HedgeGap?, onOpen: () -> Unit) {
    SectionCard("Payoff at expiry") {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Max loss", bound(c.maxLoss), Modifier.weight(1f))
            StatTile("Breakeven", c.breakEvens.firstOrNull()?.let { IndianFormat.price(it) } ?: "None", Modifier.weight(1f))
        }
        gap?.let { Text(gapSentence(it), style = MaterialTheme.typography.bodySmall, color = LocalVimanaColors.current.warning) }
        `in`.smkt.vimana.ui.common.GradientButton("See payoff and what-if", onOpen, Modifier.fillMaxWidth())
    }
}

private fun bound(b: Bound): String = when (b) {
    is Bound.Finite -> IndianFormat.rupees(b.amount, showPaise = false, signed = true)
    Bound.Unbounded -> "Unlimited"
}

