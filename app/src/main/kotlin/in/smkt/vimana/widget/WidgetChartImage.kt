package `in`.smkt.vimana.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import `in`.smkt.vimana.R
import `in`.smkt.vimana.core.widget.WidgetChart

/** The placed widget's size in dp, held upright. */
data class WidgetSize(val width: Int, val height: Int) {
    val narrow get() = width < NARROW_BELOW

    /** Whether [lines] small lines fit under the price and the change at this text size, instead of being cut in half. */
    fun fits(lines: Int, fontScale: Float) = height >= EDGES + (PRICE_BLOCK + lines * LINE) * fontScale

    companion object {
        private const val NARROW_BELOW = 240
        private const val EDGES = 30
        private const val PRICE_BLOCK = 69
        private const val LINE = 15
        val DEFAULT = WidgetSize(330, 160)

        /** Launchers report the narrowest width and the tallest height for a phone held upright; some report nothing at first. */
        fun of(options: Bundle?): WidgetSize {
            val w = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0
            val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0
            return if (w > 0 && h > 0) WidgetSize(w, h) else DEFAULT
        }
    }
}

/** Draws the session's line as a picture, since a widget cannot draw for itself. */
internal object WidgetChartImage {
    // Space the texts take around the line, in dp at normal text size; they grow with the phone's text size.
    private const val WIDE_TEXT_W = 114f
    private const val WIDE_TEXT_H = 15f
    private const val NARROW_TEXT_H = 64f
    private const val WIDE_EDGE_W = 48f
    private const val NARROW_EDGE_W = 28f
    private const val EDGE_H = 36f
    private const val MIN_W = 48f
    private const val MIN_H = 24f
    private const val MAX_W = 480f
    private const val MAX_H = 240f

    private const val LINE = 2f
    private const val DOT = 3f
    private const val DASH = 3f
    private const val FILL_ALPHA = 30
    private const val OPAQUE = 255

    /** Null when there is no room for a line worth reading. */
    fun draw(context: Context, chart: WidgetChart, size: WidgetSize, color: Int): Bitmap? {
        val font = context.resources.configuration.fontScale
        val w = size.width - if (size.narrow) NARROW_EDGE_W else WIDE_EDGE_W + WIDE_TEXT_W * font
        val h = size.height - EDGE_H - font * if (size.narrow) NARROW_TEXT_H else WIDE_TEXT_H
        if (w < MIN_W || h < MIN_H) return null
        val dp = context.resources.displayMetrics.density
        val bitmap = Bitmap.createBitmap((w.coerceAtMost(MAX_W) * dp).toInt(), (h.coerceAtMost(MAX_H) * dp).toInt(), Bitmap.Config.ARGB_8888)
        bitmap.density = context.resources.displayMetrics.densityDpi
        val room = DOT * dp // keeps the dot and the line inside the picture
        val across = bitmap.width - 2 * room
        val down = bitmap.height - 2 * room
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        chart.previousCloseY?.let { y ->
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp
            paint.color = context.getColor(R.color.widget_line)
            paint.pathEffect = DashPathEffect(floatArrayOf(DASH * dp, DASH * dp), 0f)
            canvas.drawLine(room, room + y * down, bitmap.width - room, room + y * down, paint)
            paint.pathEffect = null
        }
        val line = Path()
        chart.points.forEachIndexed { i, p ->
            val x = room + p.x * across
            val y = room + p.y * down
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val first = chart.points.first()
        val last = chart.points.last()
        val fill = Path(line).apply {
            lineTo(room + last.x * across, bitmap.height.toFloat())
            lineTo(room + first.x * across, bitmap.height.toFloat())
            close()
        }
        paint.color = color
        paint.style = Paint.Style.FILL
        paint.alpha = FILL_ALPHA
        canvas.drawPath(fill, paint)
        paint.alpha = OPAQUE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = LINE * dp
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(line, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(room + last.x * across, room + last.y * down, DOT * dp, paint)
        return bitmap
    }
}
