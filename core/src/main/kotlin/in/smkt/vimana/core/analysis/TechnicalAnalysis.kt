package `in`.smkt.vimana.core.analysis

import `in`.smkt.vimana.core.indicators.Indicators
import `in`.smkt.vimana.core.market.Candle
import java.util.Locale

enum class Trend { UP, DOWN, SIDEWAYS }
enum class Bias { BULLISH, NEUTRAL, BEARISH }

/**
 * Indicator values for the latest daily candle plus the previous session for comparison.
 * Everything is computed by [Indicators]; nothing here duplicates a formula.
 */
data class TechnicalSnapshot(
    val close: Double,
    val previousClose: Double?,
    val rsi14: Double?, val rsi14Prev: Double?,
    val macd: Double?, val macdSignal: Double?, val macdHist: Double?, val macdHistPrev: Double?,
    val ema20: Double?, val ema50: Double?, val sma200: Double?,
    val relativeVolume: Double?,
    val roc10: Double?,
    val trend: Trend?,
    val supports: List<Indicators.Level>,
    val resistances: List<Indicators.Level>,
    val bars: Int,
) {
    val nearestSupport: Double? get() = supports.filter { it.price < close }.maxByOrNull { it.price }?.price
    val nearestResistance: Double? get() = resistances.filter { it.price > close }.minByOrNull { it.price }?.price

    companion object {
        /** [daily] must be in ascending time order. */
        fun of(daily: List<Candle>): TechnicalSnapshot? {
            if (daily.isEmpty()) return null
            val c = daily.map { it.close }
            val last = c.lastIndex
            fun <T> List<T?>.at(i: Int) = if (i in indices) this[i] else null
            val rsi = Indicators.rsi(c)
            val macd = Indicators.macd(c)
            val e20 = Indicators.ema(c, 20); val e50 = Indicators.ema(c, 50); val s200 = Indicators.sma(c, 200)
            val window = daily.takeLast(120)
            val (res, sup) = Indicators.swingLevels(window.map { it.high }, window.map { it.low })
            val trend = trendOf(c.last(), e20.at(last), e50.at(last), s200.at(last), e20.at(last - 5))
            return TechnicalSnapshot(
                close = c.last(), previousClose = c.getOrNull(last - 1),
                rsi14 = rsi.at(last), rsi14Prev = rsi.at(last - 1),
                macd = macd.macd.at(last), macdSignal = macd.signal.at(last), macdHist = macd.histogram.at(last), macdHistPrev = macd.histogram.at(last - 1),
                ema20 = e20.at(last), ema50 = e50.at(last), sma200 = s200.at(last),
                relativeVolume = Indicators.relativeVolume(daily.map { it.volume }).at(last),
                roc10 = Indicators.roc(c).at(last),
                trend = trend,
                supports = sup, resistances = res,
                bars = daily.size,
            )
        }

        fun trendOf(close: Double, ema20: Double?, ema50: Double?, sma200: Double?, ema20FiveAgo: Double?): Trend? {
            if (ema20 == null || ema50 == null) return null
            val slopeUp = ema20FiveAgo?.let { ema20 > it }
            val above200 = sma200?.let { close > it }
            return when {
                close > ema20 && ema20 > ema50 && slopeUp != false && above200 != false -> Trend.UP
                close < ema20 && ema20 < ema50 && slopeUp != true && above200 != true -> Trend.DOWN
                else -> Trend.SIDEWAYS
            }
        }
    }
}

/** Observed facts and interpretations are kept apart so the UI can label them clearly. */
data class DailyAssessment(
    val bias: Bias,
    val score: Int,
    val facts: List<String>,
    val interpretations: List<String>,
    val changes: List<String>,
    val risks: List<String>,
) {
    companion object {
        /**
         * Rule-based daily view. Each signal contributes −1, 0 or +1; the total decides the bias.
         * Returns null when there is too little history to say anything.
         */
        fun of(s: TechnicalSnapshot, derivatives: DerivativesSummary? = null): DailyAssessment? {
            if (s.bars < 30 || s.rsi14 == null) return null
            val facts = mutableListOf<String>()
            val interp = mutableListOf<String>()
            val changes = mutableListOf<String>()
            val risks = mutableListOf<String>()
            var score = 0
            fun f(x: Double) = "%,.2f".format(Locale.ROOT, x)

            s.trend?.let {
                facts += "Close ${f(s.close)}; EMA20 ${s.ema20?.let(::f)}, EMA50 ${s.ema50?.let(::f)}, SMA200 ${s.sma200?.let(::f) ?: "n/a (under 200 sessions)"}."
                when (it) {
                    Trend.UP -> { score++; interp += "Trend is up: price above rising EMA20, which is above EMA50." }
                    Trend.DOWN -> { score--; interp += "Trend is down: price below falling EMA20, which is below EMA50." }
                    Trend.SIDEWAYS -> interp += "Trend is mixed; moving averages do not agree."
                }
            }
            facts += "RSI(14) ${"%.1f".format(Locale.ROOT, s.rsi14)}."
            when {
                s.rsi14 >= 70 -> { score++; risks += "RSI above 70: overbought, pullback risk."; interp += "Momentum strong but stretched." }
                s.rsi14 <= 30 -> { score--; risks += "RSI below 30: oversold, bounce risk for shorts."; interp += "Momentum weak but stretched." }
                s.rsi14 > 55 -> { score++; interp += "RSI above 55 supports buyers." }
                s.rsi14 < 45 -> { score--; interp += "RSI below 45 favours sellers." }
            }
            if (s.macdHist != null) {
                facts += "MACD histogram ${"%.2f".format(Locale.ROOT, s.macdHist)}."
                // Histogram values within 0.05% of price are noise and do not vote.
                val noise = s.close * 0.0005
                if (s.macdHist > noise) score++ else if (s.macdHist < -noise) score--
                if (s.macdHistPrev != null && (s.macdHist > 0) != (s.macdHistPrev > 0)) {
                    changes += if (s.macdHist > 0) "MACD crossed above its signal line." else "MACD crossed below its signal line."
                }
            }
            if (s.rsi14Prev != null) {
                if (s.rsi14Prev < 50 && s.rsi14 >= 50) changes += "RSI moved above 50."
                if (s.rsi14Prev >= 50 && s.rsi14 < 50) changes += "RSI moved below 50."
            }
            s.relativeVolume?.let { rv ->
                facts += "Volume ${"%.2f".format(Locale.ROOT, rv)}× the 20-session average."
                val up = s.previousClose?.let { s.close > it }
                if (rv >= 1.5 && up != null) {
                    interp += if (up) "Up move confirmed by high volume." else "Down move confirmed by high volume."
                    score += if (up) 1 else -1
                } else if (rv < 0.7) interp += "Low volume: the move lacks confirmation."
            }
            s.nearestSupport?.let { facts += "Nearest swing support ${f(it)}." }
            s.nearestResistance?.let { facts += "Nearest swing resistance ${f(it)}." }
            s.nearestSupport?.let { if ((s.close - it) / s.close < 0.015) risks += "Price is within 1.5% of support ${f(it)}; a break would weaken the structure." }
            derivatives?.let { d ->
                d.pcrOi?.let { facts += "Put-call ratio (OI) ${"%.2f".format(Locale.ROOT, it)} for ${d.expiry}." }
                d.buildUp?.let { interp += "Futures: ${it.description}." ; score += it.score }
            }
            val bias = when {
                score >= 2 -> Bias.BULLISH
                score <= -2 -> Bias.BEARISH
                else -> Bias.NEUTRAL
            }
            if (risks.isEmpty()) risks += "No specific technical warning; event risk (results, order news, index moves) still applies."
            return DailyAssessment(bias, score, facts, interp, changes, risks)
        }
    }
}
