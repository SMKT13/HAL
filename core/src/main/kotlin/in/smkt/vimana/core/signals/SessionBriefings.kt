package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** One level crossed during the session, with the bar that crossed it. */
data class LevelBreak(val name: String, val level: Double, val upward: Boolean, val time: Instant)

data class LiveBriefing(
    val last: Double,
    val lastTime: Instant,
    val vwap: Double?,
    val openingHigh: Double?,
    val openingLow: Double?,
    /** True once the 09:15–09:30 range has fully formed. */
    val openingRangeDone: Boolean,
    val breaks: List<LevelBreak>,
    val ivChange: Double?,
    val oiChange: Long?,
)

data class PostMarketBriefing(
    val day: LocalDate,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    /** Levels for the next session, from today's bar. */
    val next: Levels,
    /** Draft for tomorrow; the pre-market briefing confirms or cancels it. Never a trade by itself. */
    val draft: Briefing,
)

/** Live and post-market reads of the future's one-minute bars. Pure functions; no data is invented. */
object SessionBriefings {
    private val OR_START: LocalTime = LocalTime.of(9, 15)
    private val OR_END: LocalTime = LocalTime.of(9, 30)

    /** Today's bars only. Null when there are none yet. */
    fun live(bars: List<Candle>, day: LocalDate, levels: Levels?, ivChange: Double?, oiChange: Long?): LiveBriefing? {
        val today = bars.filter { it.time.atZone(SignalScorer.IST).toLocalDate() == day }.sortedBy { it.time }
        val last = today.lastOrNull() ?: return null
        val vol = today.sumOf { it.volume }
        val vwap = if (vol > 0) today.sumOf { (it.high + it.low + it.close) / 3 * it.volume } / vol else null
        val or = today.filter { val t = it.time.atZone(SignalScorer.IST).toLocalTime(); !t.isBefore(OR_START) && t.isBefore(OR_END) }
        val orDone = !last.time.atZone(SignalScorer.IST).toLocalTime().isBefore(OR_END)
        return LiveBriefing(last.close, last.time, vwap, or.maxOfOrNull { it.high }, or.minOfOrNull { it.low }, orDone && or.isNotEmpty(),
            breaks(today, levels), ivChange, oiChange)
    }

    /** First crossing of each pivot level today, in time order. */
    fun breaks(today: List<Candle>, levels: Levels?): List<LevelBreak> {
        if (levels == null || today.isEmpty()) return emptyList()
        val named = listOf("R2" to levels.r2, "R1" to levels.r1, "Pivot" to levels.pivot, "S1" to levels.s1, "S2" to levels.s2)
        val start = today.first().open
        return named.mapNotNull { (name, lv) ->
            val up = start < lv
            today.firstOrNull { if (up) it.high > lv else it.low < lv }?.let { LevelBreak(name, lv, up, it.time) }
        }.sortedBy { it.time }
    }

    /**
     * After the close: the day's bar from one-minute bars, next session's levels, and a draft plan built
     * with the same frozen pre-market rule (so the draft and the morning plan cannot disagree on method).
     */
    @Suppress("LongParameterList")
    fun postMarket(
        bars: List<Candle>, day: LocalDate, contract: `in`.smkt.vimana.core.market.Instrument, spotDaily: List<Candle>,
        strikes: List<`in`.smkt.vimana.core.money.Paise>, now: Instant, rules: RuleVersion = RuleVersion.V3_0,
    ): PostMarketBriefing? {
        val today = bars.filter { it.time.atZone(SignalScorer.IST).toLocalDate() == day }.sortedBy { it.time }
        if (today.isEmpty()) return null
        val bar = Candle(today.first().time, today.first().open, today.maxOf { it.high }, today.minOf { it.low }, today.last().close, today.sumOf { it.volume })
        val spot = spotDaily.filter { it.time.atZone(SignalScorer.IST).toLocalDate() <= day }
        return PostMarketBriefing(day, bar.open, bar.high, bar.low, bar.close, Levels.from(bar),
            PreMarketPlan.build(0, contract, listOf(bar), spot, now, rules = rules, strikes = strikes))
    }
}
