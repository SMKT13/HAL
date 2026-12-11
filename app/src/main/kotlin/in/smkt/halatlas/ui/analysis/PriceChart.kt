package `in`.smkt.halatlas.ui.analysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.smkt.halatlas.core.analysis.ChartModel
import `in`.smkt.halatlas.ui.theme.LocalAtlasColors

enum class ChartStyle { CANDLE, LINE }

val Ema20Color = Color(0xFF4FC3F7)
val Ema50Color = Color(0xFFFFB74D)
val Sma200Color = Color(0xFFBA68C8)

/** Price pane (80%) with volume pane (20%) and moving-average overlays. */
@Composable
fun PriceChart(model: ChartModel, style: ChartStyle, description: String, modifier: Modifier = Modifier) {
    val gain = LocalAtlasColors.current.gain
    val loss = LocalAtlasColors.current.loss
    val lineColor = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(260.dp).semantics { contentDescription = description }) {
        val n = model.candles.size
        if (n == 0) return@Canvas
        val priceH = size.height * 0.78f
        val volTop = size.height * 0.82f
        val volH = size.height - volTop
        val span = (model.priceMax - model.priceMin).takeIf { it > 0 } ?: 1.0
        val step = size.width / n
        fun x(i: Int) = step * i + step / 2
        fun y(p: Double) = (priceH - (p - model.priceMin) / span * priceH).toFloat()

        for (k in 0..3) {
            val gy = priceH * k / 3
            drawLine(grid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
        }
        val bodyW = (step * 0.7f).coerceAtLeast(1f)
        model.candles.forEachIndexed { i, c ->
            val up = c.close >= c.open
            val col = if (up) gain else loss
            if (model.volumeMax > 0) {
                val vh = (c.volume.toFloat() / model.volumeMax) * volH
                drawRect(col.copy(alpha = 0.45f), Offset(x(i) - bodyW / 2, size.height - vh), Size(bodyW, vh))
            }
            if (style == ChartStyle.CANDLE) {
                drawLine(col, Offset(x(i), y(c.high)), Offset(x(i), y(c.low)), strokeWidth = 1.2f)
                val top = y(maxOf(c.open, c.close)); val bot = y(minOf(c.open, c.close))
                drawRect(col, Offset(x(i) - bodyW / 2, top), Size(bodyW, (bot - top).coerceAtLeast(1f)))
            }
        }
        fun series(values: List<Double?>, color: Color, width: Float) {
            val path = Path()
            var started = false
            values.forEachIndexed { i, v ->
                if (v == null) { started = false; return@forEachIndexed }
                if (!started) { path.moveTo(x(i), y(v)); started = true } else path.lineTo(x(i), y(v))
            }
            drawPath(path, color, style = Stroke(width))
        }
        if (style == ChartStyle.LINE) series(model.candles.map { it.close }, lineColor, 3f)
        series(model.ema20, Ema20Color, 2f)
        series(model.ema50, Ema50Color, 2f)
        series(model.sma200, Sma200Color, 2f)
    }
}
