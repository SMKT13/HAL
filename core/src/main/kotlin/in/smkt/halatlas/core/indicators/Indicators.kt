package `in`.smkt.halatlas.core.indicators

/**
 * The single technical calculation engine used everywhere in HAL Atlas.
 * Every function returns a list aligned with the input; positions without enough history are null.
 */
object Indicators {

    fun sma(values: List<Double>, period: Int): List<Double?> {
        require(period > 0)
        val out = MutableList<Double?>(values.size) { null }
        var sum = 0.0
        for (i in values.indices) {
            sum += values[i]
            if (i >= period) sum -= values[i - period]
            if (i >= period - 1) out[i] = sum / period
        }
        return out
    }

    /** EMA seeded with the SMA of the first [period] values (standard charting convention). */
    fun ema(values: List<Double>, period: Int): List<Double?> {
        require(period > 0)
        val out = MutableList<Double?>(values.size) { null }
        if (values.size < period) return out
        val k = 2.0 / (period + 1)
        var prev = values.take(period).average()
        out[period - 1] = prev
        for (i in period until values.size) {
            prev = values[i] * k + prev * (1 - k)
            out[i] = prev
        }
        return out
    }

    /** EMA over a series that may start with nulls (used for the MACD signal line). */
    private fun emaOfNullable(values: List<Double?>, period: Int): List<Double?> {
        val first = values.indexOfFirst { it != null }
        if (first < 0) return List(values.size) { null }
        val tail = ema(values.drop(first).map { it!! }, period)
        return List(first) { null } + tail
    }

    /** RSI with Wilder smoothing. */
    fun rsi(closes: List<Double>, period: Int = 14): List<Double?> {
        require(period > 0)
        val out = MutableList<Double?>(closes.size) { null }
        if (closes.size <= period) return out
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..period) {
            val d = closes[i] - closes[i - 1]
            if (d > 0) avgGain += d else avgLoss -= d
        }
        avgGain /= period; avgLoss /= period
        out[period] = rsiValue(avgGain, avgLoss)
        for (i in period + 1 until closes.size) {
            val d = closes[i] - closes[i - 1]
            avgGain = (avgGain * (period - 1) + maxOf(d, 0.0)) / period
            avgLoss = (avgLoss * (period - 1) + maxOf(-d, 0.0)) / period
            out[i] = rsiValue(avgGain, avgLoss)
        }
        return out
    }

    private fun rsiValue(gain: Double, loss: Double): Double = when {
        loss == 0.0 && gain == 0.0 -> 50.0
        loss == 0.0 -> 100.0
        else -> 100.0 - 100.0 / (1.0 + gain / loss)
    }

    data class Macd(val macd: List<Double?>, val signal: List<Double?>, val histogram: List<Double?>)

    fun macd(closes: List<Double>, fast: Int = 12, slow: Int = 26, signalPeriod: Int = 9): Macd {
        require(fast < slow)
        val f = ema(closes, fast)
        val s = ema(closes, slow)
        val line = closes.indices.map { i -> if (f[i] != null && s[i] != null) f[i]!! - s[i]!! else null }
        val signal = emaOfNullable(line, signalPeriod)
        val hist = closes.indices.map { i -> if (line[i] != null && signal[i] != null) line[i]!! - signal[i]!! else null }
        return Macd(line, signal, hist)
    }

    /** Rate of change in percent over [period] bars. */
    fun roc(values: List<Double>, period: Int = 10): List<Double?> =
        values.indices.map { i -> if (i >= period && values[i - period] != 0.0) (values[i] - values[i - period]) * 100.0 / values[i - period] else null }

    /** Today's volume divided by the average of the previous [period] sessions. */
    fun relativeVolume(volumes: List<Long>, period: Int = 20): List<Double?> =
        volumes.indices.map { i ->
            if (i < period) null else {
                val avg = (i - period until i).sumOf { volumes[it] }.toDouble() / period
                if (avg == 0.0) null else volumes[i] / avg
            }
        }

    /**
     * Swing-pivot levels: a bar is a swing high if its high is the highest of the [strength] bars on
     * either side (and symmetrically for lows). Nearby pivots (within [mergePct]%) are merged and
     * ranked by how often price reacted there.
     */
    data class Level(val price: Double, val touches: Int)

    fun swingLevels(highs: List<Double>, lows: List<Double>, strength: Int = 3, mergePct: Double = 1.0): Pair<List<Level>, List<Level>> {
        require(highs.size == lows.size)
        val ph = mutableListOf<Double>()
        val pl = mutableListOf<Double>()
        for (i in strength until highs.size - strength) {
            val win = (i - strength)..(i + strength)
            if (win.all { highs[it] <= highs[i] } && win.count { highs[it] == highs[i] } == 1) ph += highs[i]
            if (win.all { lows[it] >= lows[i] } && win.count { lows[it] == lows[i] } == 1) pl += lows[i]
        }
        return cluster(ph, mergePct) to cluster(pl, mergePct)
    }

    private fun cluster(points: List<Double>, mergePct: Double): List<Level> {
        val sorted = points.sorted()
        val out = mutableListOf<MutableList<Double>>()
        for (p in sorted) {
            val last = out.lastOrNull()
            if (last != null && (p - last.average()) / last.average() * 100 <= mergePct) last += p else out += mutableListOf(p)
        }
        return out.map { Level(it.average(), it.size) }
    }
}
