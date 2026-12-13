package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import java.time.LocalDate

/** A backtest-lab run: the replay, whether it used the spot proxy, and how much of the window the data covered. */
data class LabResult(
    val period: Period,
    val replay: ReplayResult,
    /** True when HAL cash-market prices stood in for the future (180D and 1Y). */
    val spotProxy: Boolean,
    val requestedFrom: LocalDate?,
    /** Set for a Custom range; [period] is then not used for the window. */
    val window: LabWindow? = null,
    val interval: LabInterval = LabInterval.M1,
) {
    val label: String get() = window?.let { "${it.from} to ${it.to}" } ?: period.label

    /** Closed trades in exit order with running net P&L and drawdown, for the equity curve. */
    val equity: List<EquityPoint> get() = EquityCurve.of(replay.items)

    /** Null when the stored data reaches back to the start of the window. */
    val coverageNote: String?
        get() {
            val from = replay.from ?: return "No stored one-minute bars in this window."
            val wanted = requestedFrom ?: return null
            return if (from.isAfter(wanted.plusDays(GRACE_DAYS))) "Data starts $from, so the window is shorter than $label." else null
        }

    private companion object { const val GRACE_DAYS = 5L }
}

/**
 * Runs the pre-market rule over a look-back window. 30D and 90D use the stored one-minute bars of the
 * future. 180D and 1Y use HAL cash-market bars as a labelled proxy: no futures basis, no rollover,
 * levels and fills from the stock price, sized as one lot of the current future. Read-only.
 */
object BacktestLab {
    fun run(
        period: Period,
        contract: Instrument,
        futureDaily: List<Candle>,
        futureMinute: List<Candle>,
        spotDaily: List<Candle>,
        spotMinute: List<Candle>,
        today: LocalDate,
        rules: RuleVersion,
        costs: CostModel,
    ): LabResult {
        val proxy = period == Period.D180 || period == Period.Y1
        val from = period.from(today)
        fun inWindow(c: Candle) = from == null || !c.time.atZone(SignalScorer.IST).toLocalDate().isBefore(from)
        val r = if (proxy) {
            Replay.run(contract, spotDaily, spotDaily, spotMinute.filter(::inWindow), today, rules, costModel = costs)
        } else {
            Replay.run(contract, futureDaily, spotDaily, futureMinute.filter(::inWindow), today, rules, costModel = costs)
        }
        return LabResult(period, r, proxy, from)
    }

    /**
     * A Custom window on stored candles of [interval]. Within the last 90 days it uses the future; older
     * windows use HAL cash-market candles as the labelled spot proxy, as the 180D and 1Y periods do.
     * Daily candles are placed at the 09:15 open so the 08:45 plan can trade them; they are not changed otherwise.
     */
    @Suppress("LongParameterList")
    fun runWindow(
        w: LabWindow, interval: LabInterval, contract: Instrument, futureDaily: List<Candle>, futureBars: List<Candle>,
        spotDaily: List<Candle>, spotBars: List<Candle>, today: LocalDate, rules: RuleVersion, costs: CostModel,
    ): LabResult {
        val proxy = usesProxy(w, today)
        fun day(c: Candle) = c.time.atZone(SignalScorer.IST).toLocalDate()
        val bars = (if (proxy) spotBars else futureBars).filter { !day(it).isBefore(w.from) && !day(it).isAfter(w.to) }
            .map { if (interval == LabInterval.D1) it.copy(time = day(it).atTime(OPEN).atZone(SignalScorer.IST).toInstant()) else it }
        val levels = if (proxy) spotDaily else futureDaily
        val r = Replay.run(contract, levels, spotDaily, bars, w.to.plusDays(1), rules, costModel = costs, barMinutes = interval.barMinutes)
        return LabResult(Period.ALL, r, proxy, w.from, w, interval)
    }

    /** True when a Custom window starts more than 90 days back, before the current future's stored history. */
    fun usesProxy(w: LabWindow, today: LocalDate): Boolean = w.from.isBefore(today.minusDays(FUTURE_DAYS - 1))

    private const val FUTURE_DAYS = 90L
    private val OPEN: java.time.LocalTime = java.time.LocalTime.of(9, 15)
}
