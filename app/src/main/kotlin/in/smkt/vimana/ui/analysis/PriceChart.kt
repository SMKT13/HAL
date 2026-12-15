package `in`.smkt.vimana.ui.analysis

import androidx.compose.foundation.Canvas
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
fun PriceChart(
    model: ChartModel,
    style: ChartStyle,
    description: String,
    modifier: Modifier = Modifier,
    showAverages: Boolean = true,
    scrubIndex: Int? = null,
    onScrub: (Int?) -> Unit = {},
    height: Dp = 240.dp,
) {
    val colors = LocalVimanaColors.current
    val gain = colors.gain
    val loss = colors.loss
    val n = model.candles.size
    val up = n == 0 || model.candles.last().close >= model.candles.first().close
    val lineColor = if (up) gain else loss
    val guide = MaterialTheme.colorScheme.onSurfaceVariant
    val baseline = MaterialTheme.colorScheme.outline
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = description }
            .pointerInput(n) {
                if (n == 0) return@pointerInput
                fun idx(x: Float) = ((x / size.width) * n).toInt().coerceIn(0, n - 1)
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
            },
    ) {
        if (n == 0) return@Canvas
        val priceH = size.height * 0.84f
        val volTop = size.height * 0.88f
        val volH = size.height - volTop
        val pad = (model.priceMax - model.priceMin) * 0.06
        val lo = model.priceMin - pad
        val span = (model.priceMax + pad - lo).takeIf { it > 0 } ?: 1.0
        val step = size.width / n
        fun x(i: Int) = step * i + step / 2
        fun y(p: Double) = (priceH - (p - lo) / span * priceH).toFloat()

        // Volume strip, muted so price stays the focus.
        if (model.volumeMax > 0) {
            val bw = (step * 0.6f).coerceAtLeast(1f)
            model.candles.forEachIndexed { i, c ->
                val vh = (c.volume.toFloat() / model.volumeMax) * volH
                val col = if (c.close >= c.open) gain else loss
                drawRect(col.copy(alpha = 0.28f), Offset(x(i) - bw / 2, size.height - vh), Size(bw, vh))
            }
        }

        // Dotted line at the period's first close (the reference the change is measured from).
        val ref = y(model.candles.first().close)
        drawLine(baseline, Offset(0f, ref), Offset(size.width, ref), strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))

        if (style == ChartStyle.CANDLE) {
            val bodyW = (step * 0.65f).coerceAtLeast(1f)
            model.candles.forEachIndexed { i, c ->
                val col = if (c.close >= c.open) gain else loss
                drawLine(col, Offset(x(i), y(c.high)), Offset(x(i), y(c.low)), strokeWidth = 1.2f)
                val top = y(maxOf(c.open, c.close)); val bot = y(minOf(c.open, c.close))
                drawRect(col, Offset(x(i) - bodyW / 2, top), Size(bodyW, (bot - top).coerceAtLeast(1f)))
            }
        } else {
            val line = Path()
            model.candles.forEachIndexed { i, c -> if (i == 0) line.moveTo(x(i), y(c.close)) else line.lineTo(x(i), y(c.close)) }
            val fill = Path().apply {
                addPath(line)
                lineTo(x(n - 1), priceH); lineTo(x(0), priceH); close()
            }
            // Line takes the period's direction (green up, red down), with a faint fill; the change text carries the sign too.
            val dir = if (model.candles.last().close >= model.candles.first().close) gain else loss
            drawPath(fill, Brush.verticalGradient(listOf(dir.copy(alpha = 0.16f), dir.copy(alpha = 0f)), endY = priceH))
            drawPath(line, dir,
                style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        if (showAverages) {
            fun series(values: List<Double?>, color: Color) {
                val path = Path()
                var started = false
                values.forEachIndexed { i, v ->
                    if (v == null) { started = false; return@forEachIndexed }
                    if (!started) { path.moveTo(x(i), y(v)); started = true } else path.lineTo(x(i), y(v))
                }
                drawPath(path, color.copy(alpha = 0.9f), style = Stroke(1.4.dp.toPx()))
            }
            series(model.ema20, Ema20Color)
            series(model.ema50, Ema50Color)
            series(model.sma200, Sma200Color)
        }

        // Scrub guide: vertical line plus a dot on the close.
        scrubIndex?.takeIf { it in 0 until n }?.let { i ->
            val cx = x(i); val cy = y(model.candles[i].close)
            drawLine(guide.copy(alpha = 0.6f), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1.dp.toPx())
            drawCircle(lineColor, 5.dp.toPx(), Offset(cx, cy))
            drawCircle(Color.White, 2.dp.toPx(), Offset(cx, cy))
        }
    }
}
