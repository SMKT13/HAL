package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.news.NewsLabel
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The v3.0 live rule. Paper only until [PAPER_UNTIL] live signals have been scored. Frozen like the
 * pre-market rule; deterministic, so re-running it on the same bars always finds the same signal.
 *
 * - Waits for the 09:15–09:30 opening range; looks for the first one-minute close beyond it before 14:30.
 * - Up: close above the range high and above VWAP, pre-market bias not short. Down: the mirror.
 * - No signal on a Volatile day (regime filter).
 * - Entry zone: the range edge to 10% of the range beyond it; stop at the other side of the range;
 *   Target 1 one risk away, Target 2 two risks away.
 * - Up gives 1 lot of the future and a bought ATM CE; down gives only a bought ATM PE (short futures are off).
 */
object LiveRule {
    const val PAPER_UNTIL = 30
    private val OR_END: LocalTime = LocalTime.of(9, 30)
    private val LAST_SIGNAL: LocalTime = LocalTime.of(14, 30)
    private const val ZONE_FRACTION = 0.10
    private const val VOLATILE = "Volatile"
    private const val PAISE = 100.0
    private const val ONE_MINUTE = 60L
    private const val T2_RISKS = 2

    data class Result(val future: Signal?, val option: Signal?, val note: String)

    @Suppress("LongParameterList", "ReturnCount")
    fun find(
        contract: Instrument, bars: List<Candle>, day: LocalDate, bias: Bias, regime: String?, strikes: List<Paise>,
        firstId: Long, rules: RuleVersion = RuleVersion.V3_0,
    ): Result {
        if (regime == VOLATILE) return Result(null, null, "Volatile day: no live signals.")
        val today = bars.filter { it.time.atZone(SignalScorer.IST).toLocalDate() == day }.sortedBy { it.time }
        val or = today.filter { it.time.atZone(SignalScorer.IST).toLocalTime().isBefore(OR_END) }
        val after = today.filter { val t = it.time.atZone(SignalScorer.IST).toLocalTime(); !t.isBefore(OR_END) && t.isBefore(LAST_SIGNAL) }
        if (or.isEmpty() || after.isEmpty()) return Result(null, null, "Waiting for the opening range and the first bars after 09:30.")
        val hi = or.maxOf { it.high }
        val lo = or.minOf { it.low }
        var vol = or.sumOf { it.volume }
        var pv = or.sumOf { typical(it) * it.volume }
        for (c in after) {
            vol += c.volume
            pv += typical(c) * c.volume
            val vwap = if (vol > 0) pv / vol else c.close
            val up = c.close > hi && c.close > vwap && bias != Bias.SHORT
            val down = c.close < lo && c.close < vwap && bias != Bias.LONG
            if (!up && !down) continue
            return build(Break(contract, c, up, hi, lo, vwap, regime, strikes, firstId, rules))
        }
        return Result(null, null, "No opening-range break with VWAP agreement yet.")
    }

    private class Break(
        val contract: Instrument, val bar: Candle, val up: Boolean, val hi: Double, val lo: Double, val vwap: Double,
        val regime: String?, val strikes: List<Paise>, val firstId: Long, val rules: RuleVersion,
    )

    @Suppress("CyclomaticComplexMethod") // one if-up/if-down choice per level; splitting it hides the symmetry
    private fun build(b: Break): Result {
        val up = b.up
        val dir = if (up) Direction.LONG else Direction.SHORT
        val tick = b.rules.tick.value
        val band = ZONE_FRACTION * (b.hi - b.lo)
        val zLo = if (up) r(b.hi, tick) else r(b.lo - band, tick)
        val zHi = if (up) r(b.hi + band, tick) else r(b.lo, tick)
        val stop = if (up) r(b.lo, tick) else r(b.hi, tick)
        val risk = if (up) zHi - stop else stop - zLo
        if (risk <= 0) return Result(null, null, "Opening range too narrow to set a stop.")
        val step = if (up) risk else -risk
        val edge = if (up) zHi else zLo
        val issued = b.bar.time.plusSeconds(ONE_MINUTE)
        val why = "Live (paper): ${if (up) "closed above" else "closed below"} the opening range ${fmt(if (up) b.hi else b.lo)} " +
            "and ${if (up) "above" else "below"} VWAP ${fmt(b.vwap)} at ${b.bar.time.atZone(SignalScorer.IST).toLocalTime()}."
        fun sig(id: Long, inst: Instrument, levelsOn: Instrument?) = Signal(
            id, inst, if (levelsOn != null) Direction.LONG else dir, Paise(zLo), Paise(zHi), Paise(stop), Paise(edge + step),
            Paise(edge + T2_RISKS * step), Validity.INTRADAY, SignalSource.LIVE, issued, b.rules, b.regime, why, levelsOn, dir,
        )
        val c = b.contract
        val strike = b.strikes.minByOrNull { abs(it.value - (b.bar.close * PAISE).roundToLong()) }
        val option = strike?.let {
            sig(b.firstId + 1, Instrument(c.underlying, if (up) InstrumentType.CALL else InstrumentType.PUT, c.expiry, it, c.lotSize), c)
        }
        return Result(if (up) sig(b.firstId, c, null) else null, option, why)
    }

    private const val THREE = 3.0
    private fun typical(c: Candle) = (c.high + c.low + c.close) / THREE

    private fun r(rupees: Double, tick: Long) = ((rupees * PAISE) / tick).roundToLong() * tick
    private fun fmt(v: Double) = "₹" + String.format(java.util.Locale.ROOT, "%,.2f", v)
}

/** Days with HAL news that commonly moves the stock (results, orders, board meetings, dividends). */
object EventDays {
    private val WORDS = listOf("result", "quarter", "q1 ", "q2 ", "q3 ", "q4 ", "order", "contract", "board meeting", "dividend", "earnings")

    /** A label from news sorting decides when there is one; otherwise the words in the title do. */
    fun isEvent(title: String, label: NewsLabel?): Boolean = if (label != null) label.type.event && label.important else hasWord(title)

    private fun hasWord(title: String): Boolean { val t = title.lowercase() + " "; return WORDS.any { it in t } }

    fun from(items: List<Pair<LocalDate, String>>): Map<LocalDate, List<String>> =
        items.filter { (_, title) -> hasWord(title) }
            .groupBy({ it.first }, { it.second })
}
