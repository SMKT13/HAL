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
) {
    /** Null when the stored data reaches back to the start of the window. */
    val coverageNote: String?
        get() {
            val from = replay.from ?: return "No stored one-minute bars in this window."
            val wanted = requestedFrom ?: return null
            return if (from.isAfter(wanted.plusDays(GRACE_DAYS))) "Data starts $from, so the window is shorter than ${period.label}." else null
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
}
