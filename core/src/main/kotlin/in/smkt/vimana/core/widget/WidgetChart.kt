package `in`.smkt.vimana.core.widget

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.MarketHours
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * One session's price line for the widget, ready to draw: x runs from the 09:15 open (0) to the 15:30 close (1), so a
 * part-finished day fills only part of the width; y runs from the top (0) to the bottom (1).
 */
data class WidgetChart(val points: List<Point>, val previousCloseY: Float?, val low: Double, val high: Double) {
    data class Point(val x: Float, val y: Float)

    companion object {
        private val OPEN: LocalTime = MarketHours.OPEN
        private val CLOSE: LocalTime = MarketHours.CASH_CLOSE
        private val SESSION_MINUTES = Duration.between(OPEN, CLOSE).toMinutes().toFloat()
        private const val BAR_MINUTES = 5L
        /** With no bars for this long before the price, the line between them would be a guess. */
        private const val MAX_GAP_MINUTES = 30f

        /**
         * [bars] are stored 5-minute bars, oldest first; only those of [session] count. [last] was quoted at [lastAt] in
         * the same session and ends the line. Null when the bars do not reach the price: a gap is never drawn over.
         */
        fun of(bars: List<Candle>, session: LocalDate, last: Double, lastAt: ZonedDateTime, previousClose: Double?): WidgetChart? {
            val day = bars.map { it to it.time.atZone(lastAt.zone) }
                .filter { (_, t) -> t.toLocalDate() == session && !t.toLocalTime().isBefore(OPEN) && t.toLocalTime().isBefore(CLOSE) }
            // A price quoted after the session's date (a holiday or weekend fetch) is that session's close.
            val end = if (lastAt.toLocalDate() == session) minutes(lastAt.toLocalTime()) else SESSION_MINUTES
            val opening = day.firstOrNull()?.let { (b, t) -> minutes(t.toLocalTime()) to b.open }
            val line = (listOfNotNull(opening) + day.map { (b, t) -> minutes(t.toLocalTime().plusMinutes(BAR_MINUTES)) to b.close })
                .filter { it.first < end }
            if (line.isEmpty() || end - line.last().first > MAX_GAP_MINUTES) return null
            return scaled(line + (end to last), previousClose, minOf(day.minOf { it.first.low }, last), maxOf(day.maxOf { it.first.high }, last))
        }

        private fun scaled(line: List<Pair<Float, Double>>, previousClose: Double?, low: Double, high: Double): WidgetChart {
            val shown = line.map { it.second } + listOfNotNull(previousClose)
            val top = shown.max()
            val span = (top - shown.min()).takeIf { it > 0 }
            fun y(p: Double) = if (span == null) MIDDLE else ((top - p) / span).toFloat()
            return WidgetChart(line.map { (m, p) -> Point(m / SESSION_MINUTES, y(p)) }, previousClose?.let(::y), low, high)
        }

        private fun minutes(t: LocalTime) = (Duration.between(OPEN, t).toMinutes().toFloat()).coerceIn(0f, SESSION_MINUTES)
        private const val MIDDLE = 0.5f
    }
}
