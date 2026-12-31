package `in`.smkt.vimana.core.journal

import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedRow
import java.time.LocalDate

/** An amount standing on (or entered for) a date. */
data class ResultPoint(val date: LocalDate, val total: Paise)

/** Closed trades of one kind, in one financial year or ([year] null) in all of them, net of charges. */
data class ResultGroup(val type: InstrumentType, val year: FinancialYear?, val net: Paise, val trades: Int)

/**
 * The booked result over time: one point for each day something was booked, the lowest point, what was won back since, and
 * which kinds of trade helped and hurt. Booked amounts only, net of charges; what open positions were worth on past days is not known.
 */
data class ResultStory(
    /** Lifetime booked result after each day with a booking, oldest first; never empty. */
    val points: List<ResultPoint>,
    /** The lowest the result has been (its latest day, if reached twice); null if it was never below zero. */
    val lowest: ResultPoint?,
    /** The lifetime loss entered as one figure, which stands on the line at its own date; null if none. */
    val enteredAsOne: ResultPoint?,
    /** Best and worst kind of trade in a financial year, puts left out; null when none made or lost money. */
    val best: ResultGroup?,
    val worst: ResultGroup?,
    /** Every closed put, all years; null without any. */
    val puts: ResultGroup?,
) {
    /** Booked since [lowest]; null without one. */
    val wonBack: Paise? get() = lowest?.let { points.last().total - it.total }

    /** [wonBack] as a share of the lowest point; over 100 once the result is above zero. */
    val wonBackPercent: Int? get() = lowest?.let { low -> (wonBack!!.value * PERCENT / -low.total.value).toInt() }

    companion object {
        private const val PERCENT = 100L

        /** From every booked amount ([events]) and the closed trades among them ([rows]); null when nothing is booked. */
        fun of(events: List<RealisedEvent>, rows: List<RealisedRow>): ResultStory? {
            if (events.isEmpty()) return null
            var total = 0L
            val points = events.groupBy { it.date }.toSortedMap().map { (date, day) ->
                total += day.sumOf { it.amount.value }
                ResultPoint(date, Paise(total))
            }
            val low = points.minOf { it.total.value }
            val entered = events.filter { LossRecovery.isCarriedForward(it.note) }
            val (puts, others) = rows.partition { it.type == InstrumentType.PUT }
            val groups = others.groupBy { it.type to FinancialYear.of(it.date) }.map { (k, rs) -> group(k.first, k.second, rs) }
            return ResultStory(
                points = points,
                lowest = points.last { it.total.value == low }.takeIf { low < 0 },
                enteredAsOne = entered.minOfOrNull { it.date }?.let { d -> ResultPoint(d, Paise(entered.sumOf { it.amount.value })) }
                    ?.takeIf { it.total.value != 0L },
                best = groups.maxByOrNull { it.net.value }?.takeIf { it.net.value > 0 },
                worst = groups.minByOrNull { it.net.value }?.takeIf { it.net.value < 0 },
                puts = if (puts.isEmpty()) null else group(InstrumentType.PUT, null, puts),
            )
        }

        private fun group(type: InstrumentType, year: FinancialYear?, rows: List<RealisedRow>) =
            ResultGroup(type, year, Paise(rows.sumOf { it.net.value }), rows.size)
    }
}
