package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.LocalTime

data class ReplayResult(
    val rules: RuleVersion,
    val from: LocalDate?,
    val to: LocalDate?,
    /** Sessions with enough data to build a plan. */
    val sessions: Int,
    val noTradeDays: Int,
    val items: List<ScoredSignal>,
)

/**
 * Replays the frozen pre-market rule on stored history: for every session with one-minute bars, the plan
 * is built only from daily bars before that session (no look-ahead), issued at 08:45, and scored with the
 * same fill and exit rules as the forward test. Futures only: past option bars are not stored.
 * The result is a replay, never written to the forward-test ledger.
 */
object Replay {
    private val ISSUE: LocalTime = LocalTime.of(8, 45)

    fun run(
        contract: Instrument,
        contractDaily: List<Candle>,
        spotDaily: List<Candle>,
        minuteBars: List<Candle>,
        today: LocalDate,
        rules: RuleVersion = RuleVersion.V3_0,
        cost: Paise = Paise.ZERO,
        costModel: CostModel = CostModel.flat(cost),
        /** Bar length of [minuteBars]: 1, 30 or [SignalScorer.DAILY_BAR]. */
        barMinutes: Int = 1,
    ): ReplayResult {
        fun date(c: Candle) = c.time.atZone(SignalScorer.IST).toLocalDate()
        val days = minuteBars.map(::date).distinct().sorted().filter { it < today }
        val signals = mutableListOf<Signal>()
        var sessions = 0
        var noTrade = 0
        days.forEachIndexed { i, d ->
            val prior = contractDaily.filter { date(it) < d }
            val spot = spotDaily.filter { date(it) < d }
            // Skip a day whose previous session has minute bars but no daily bar: its levels would come from the wrong day.
            val lastDaily = prior.maxOfOrNull(::date)
            if (lastDaily == null || days.any { it > lastDaily && it < d }) return@forEachIndexed
            val b = PreMarketPlan.build(i.toLong() + 1, contract, prior, spot, d.atTime(ISSUE).atZone(SignalScorer.IST).toInstant(), rules)
            if (b.levels == null || b.sma20 == null) return@forEachIndexed
            sessions++
            b.signal?.let(signals::add) ?: noTrade++
        }
        val items = SignalLedger.resolve(signals, emptyMap()) { SignalScorer.score(it, minuteBars, costModel = costModel, barMinutes = barMinutes) }
        return ReplayResult(rules, days.firstOrNull(), days.lastOrNull(), sessions, noTrade, items)
    }

    /** Groups by the regime tag the signal was issued under; untagged signals go under "Untagged". */
    fun byRegime(items: List<ScoredSignal>): Map<String, Scorecard> =
        items.groupBy { it.signal.regime ?: "Untagged" }.toSortedMap().mapValues { Scorecard.of(it.value) }
}
