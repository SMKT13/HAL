package `in`.smkt.vimana.ui.analysis

import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.foundation.Canvas
import `in`.smkt.vimana.core.analysis.LevelFit
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.runtime.remember
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.analysis.ChartModel
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

enum class ChartStyle { CANDLE, LINE }

val Ema20Color = Color(0xFFF472B6) // pink: distinct from the cyan-blue price line
val Ema50Color = Color(0xFFF59E0B)
val Sma200Color = Color(0xFFA855F7)

/**
 * Price pane with a thin volume strip and optional moving-average overlays.
 * Press and drag to read any bar: [onScrub] gets the bar index, or null when the finger lifts.
 * The line colour follows the period's direction (first to last close).
 */
@Composable
internal fun PriceChart(
    model: ChartModel,
    style: ChartStyle,
    description: String,
    modifier: Modifier = Modifier,
    showAverages: Boolean = true,
    scrubIndex: Int? = null,
    onScrub: (Int?) -> Unit = {},
    height: Dp = 240.dp,
    levels: List<ChartLevel> = emptyList(),
) {
    val fit = remember(model, levels) { LevelFit.of(model.priceMin, model.priceMax, levels) { it.price } }
    val names = levelNames(fit.shown)
    val gutter = names.maxOfOrNull { it.text.size.width }?.let { it + with(LocalDensity.current) { LABEL_GAP.toPx() } } ?: 0f
    val v = LocalVimanaColors.current
    val n = model.candles.size
    val guide = MaterialTheme.colorScheme.onSurfaceVariant
    val baseline = MaterialTheme.colorScheme.outline
    Canvas(
        modifier.fillMaxWidth().height(height).semantics { contentDescription = description }.pointerInput(n, gutter) { readBars(n, gutter, onScrub) },
    ) {
        if (n == 0) return@Canvas
        val plot = Plot(model, fit, size.width - gutter, size)
        drawVolume(plot, v.gain, v.loss)
        // Dotted line at the period's first close (the reference the change is measured from).
        val ref = plot.y(model.candles.first().close)
        drawLine(baseline, Offset(0f, ref), Offset(plot.width, ref), strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        // The line takes the period's direction (green up, red down); the change text carries the sign too.
        val direction = if (model.candles.last().close >= model.candles.first().close) v.gain else v.loss
        if (style == ChartStyle.CANDLE) drawCandles(plot, v.gain, v.loss) else drawCloses(plot, direction)
        if (showAverages) {
            drawAverage(plot, model.ema20, Ema20Color)
            drawAverage(plot, model.ema50, Ema50Color)
            drawAverage(plot, model.sma200, Sma200Color)
        }
        drawLevels(names, plot)
        scrubIndex?.takeIf { it in 0 until n }?.let { drawGuide(plot, it, guide, direction) }
    }
}

/** Reports the bar under the finger while it is down, then null when it lifts. */
private suspend fun PointerInputScope.readBars(n: Int, gutter: Float, onScrub: (Int?) -> Unit) {
    if (n == 0) return
    fun idx(x: Float) = ((x / (size.width - gutter)) * n).toInt().coerceIn(0, n - 1)
    awaitEachGesture {
        val down = awaitFirstDown()
        onScrub(idx(down.position.x))
        do {
            val ev = awaitPointerEvent()
            val c = ev.changes.firstOrNull() ?: break
            if (c.pressed) { onScrub(idx(c.position.x)); c.consume() }
        } while (ev.changes.any { it.pressed })
        onScrub(null)
    }
}

/** Where bars and prices fall on the canvas: prices in the top part, a thin volume strip at the foot. */
private class Plot(val model: ChartModel, fit: LevelFit<ChartLevel>, val width: Float, size: Size) {
    private val pad = (fit.max - fit.min) * PAD
    private val lo = fit.min - pad
    private val span = (fit.max + pad - lo).takeIf { it > 0 } ?: 1.0
    val step = width / model.candles.size
    val priceH = size.height * PRICE_SHARE
    val foot = size.height
    val volumeH = size.height * VOLUME_SHARE
    fun x(i: Int) = step * i + step / 2
    fun y(p: Double) = (priceH - (p - lo) / span * priceH).toFloat()
}

private const val PAD = 0.06
private const val PRICE_SHARE = 0.84f
private const val VOLUME_SHARE = 0.12f

/** Muted, so the price stays the focus. */
private fun DrawScope.drawVolume(p: Plot, gain: Color, loss: Color) {
    if (p.model.volumeMax <= 0) return
    val bw = (p.step * 0.6f).coerceAtLeast(1f)
    p.model.candles.forEachIndexed { i, c ->
        val vh = (c.volume.toFloat() / p.model.volumeMax) * p.volumeH
        drawRect((if (c.close >= c.open) gain else loss).copy(alpha = 0.28f), Offset(p.x(i) - bw / 2, p.foot - vh), Size(bw, vh))
    }
}

private fun DrawScope.drawCandles(p: Plot, gain: Color, loss: Color) {
    val bodyW = (p.step * 0.65f).coerceAtLeast(1f)
    p.model.candles.forEachIndexed { i, c ->
        val col = if (c.close >= c.open) gain else loss
        drawLine(col, Offset(p.x(i), p.y(c.high)), Offset(p.x(i), p.y(c.low)), strokeWidth = 1.2f)
        val top = p.y(maxOf(c.open, c.close)); val bot = p.y(minOf(c.open, c.close))
        drawRect(col, Offset(p.x(i) - bodyW / 2, top), Size(bodyW, (bot - top).coerceAtLeast(1f)))
    }
}

private fun DrawScope.drawCloses(p: Plot, color: Color) {
    val bars = p.model.candles
    val line = Path()
    bars.forEachIndexed { i, c -> if (i == 0) line.moveTo(p.x(i), p.y(c.close)) else line.lineTo(p.x(i), p.y(c.close)) }
    val fill = Path().apply {
        addPath(line)
        lineTo(p.x(bars.lastIndex), p.priceH); lineTo(p.x(0), p.priceH); close()
    }
    drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.16f), color.copy(alpha = 0f)), endY = p.priceH))
    drawPath(line, color, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawAverage(p: Plot, values: List<Double?>, color: Color) {
    val path = Path()
    var started = false
    values.forEachIndexed { i, v ->
        if (v == null) { started = false; return@forEachIndexed }
        if (!started) { path.moveTo(p.x(i), p.y(v)); started = true } else path.lineTo(p.x(i), p.y(v))
    }
    drawPath(path, color.copy(alpha = 0.9f), style = Stroke(1.4.dp.toPx()))
}

/** The touched bar: a vertical line and a dot on its close. */
private fun DrawScope.drawGuide(p: Plot, i: Int, guide: Color, dot: Color) {
    val at = Offset(p.x(i), p.y(p.model.candles[i].close))
    drawLine(guide.copy(alpha = 0.6f), Offset(at.x, 0f), Offset(at.x, p.foot), strokeWidth = 1.dp.toPx())
    drawCircle(dot, 5.dp.toPx(), at)
    drawCircle(Color.White, 2.dp.toPx(), at)
}

private val LABEL_GAP = 6.dp

/** A level with its name already measured, so the chart can leave room for it on the right. */
private class LevelName(val level: ChartLevel, val text: TextLayoutResult, val color: Color)

@Composable
private fun levelNames(levels: List<ChartLevel>): List<LevelName> {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val warning = LocalVimanaColors.current.warning
    return levels.map { l ->
        val color = if (l.kind == ChartLevel.Kind.WARNING) warning else muted
        LevelName(l, measurer.measure(l.name, style.copy(color = color), maxLines = 1), color)
    }
}

/** Dashed lines across the plot with their names in the margin; names that would touch move down a little, highest first. */
private fun DrawScope.drawLevels(names: List<LevelName>, p: Plot) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
    val tops = labelTops(names.map { p.y(it.level.price) - it.text.size.height / 2f }, names.map { it.text.size.height.toFloat() }, p.priceH)
    names.forEachIndexed { i, n ->
        val at = p.y(n.level.price)
        drawLine(n.color, Offset(0f, at), Offset(p.width, at), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        drawText(n.text, topLeft = Offset(p.width + LABEL_GAP.toPx(), tops[i]))
    }
}

/** Where each label's top goes so that none overlaps the one above it and all stay between 0 and [bottom]. [wanted] runs top to bottom. */
internal fun labelTops(wanted: List<Float>, heights: List<Float>, bottom: Float): List<Float> {
    val tops = wanted.toMutableList()
    for (i in tops.indices) tops[i] = maxOf(tops[i], if (i == 0) 0f else tops[i - 1] + heights[i - 1])
    for (i in tops.indices.reversed()) tops[i] = minOf(tops[i], (if (i == tops.lastIndex) bottom else tops[i + 1]) - heights[i])
    return tops
}
