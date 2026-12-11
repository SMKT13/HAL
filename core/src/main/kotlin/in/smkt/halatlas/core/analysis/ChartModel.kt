package `in`.smkt.halatlas.core.analysis

import `in`.smkt.halatlas.core.indicators.Indicators
import `in`.smkt.halatlas.core.market.Candle
import java.time.Duration
import java.time.Instant

enum class ChartRange(val label: String, val interval: String, val window: Duration) {
    D1("1D", "5m", Duration.ofDays(1)),
    W1("1W", "30m", Duration.ofDays(7)),
    M1("1M", "1d", Duration.ofDays(31)),
    M3("3M", "1d", Duration.ofDays(92)),
    Y1("1Y", "1d", Duration.ofDays(366)),
}

/**
 * Everything the chart needs to draw, already sliced to the visible window. Overlays are computed
 * on the full history (so moving averages are warmed up) and then sliced, using the shared engine.
 */
data class ChartModel(
    val candles: List<Candle>,
    val ema20: List<Double?>,
    val ema50: List<Double?>,
    val sma200: List<Double?>,
    val priceMin: Double,
    val priceMax: Double,
    val volumeMax: Long,
) {
    val isEmpty get() = candles.isEmpty()

    companion object {
        /**
         * [history] is ascending. For 1D the window is the latest session present in the data
         * (not "the last 24 hours"), so a weekend still shows Friday's session.
         */
        fun of(history: List<Candle>, range: ChartRange): ChartModel {
            if (history.isEmpty()) return ChartModel(emptyList(), emptyList(), emptyList(), emptyList(), 0.0, 0.0, 0)
            val closes = history.map { it.close }
            val e20 = Indicators.ema(closes, 20)
            val e50 = Indicators.ema(closes, 50)
            val s200 = Indicators.sma(closes, 200)
            val last = history.last().time
            val start: Instant = if (range == ChartRange.D1) {
                val day = last.atZone(IST_ZONE).toLocalDate()
                day.atStartOfDay(IST_ZONE).toInstant()
            } else last.minus(range.window)
            val from = history.indexOfFirst { !it.time.isBefore(start) }.coerceAtLeast(0)
            val vis = history.subList(from, history.size)
            val o20 = e20.subList(from, history.size)
            val o50 = e50.subList(from, history.size)
            val o200 = s200.subList(from, history.size)
            val values = vis.flatMap { listOf(it.low, it.high) } + (o20 + o50 + o200).filterNotNull()
            return ChartModel(vis, o20, o50, o200, values.min(), values.max(), vis.maxOf { it.volume })
        }

        val IST_ZONE: java.time.ZoneId = java.time.ZoneId.of("Asia/Kolkata")
    }
}
