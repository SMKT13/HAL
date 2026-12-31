package `in`.smkt.vimana.core.planning

import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.market.FinancialsFreshness
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.ExpiryPayoff
import `in`.smkt.vimana.core.risk.Leg
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The open HAL legs with what is already booked, for asking "what if HAL is at this price on that day". Exact arithmetic: an option
 * counts at its settlement value on the day asked about, so time value left in a later one is not counted. A bought option that
 * ended before that day counts as ended worthless, because the price on its own last day is not known.
 */
class AheadBook(private val legs: List<Leg>, private val booked: Paise, private val openCharges: Paise) {

    /** The whole HAL result if HAL is at [price] on [day] and everything is closed there. Closing charges are not known. */
    fun resultAt(price: Paise, day: LocalDate): Paise = ExpiryPayoff(counting(day)).at(price) + fixed(day)

    /** The price on [day] where [resultAt] is zero, the nearest one to [from]; null if no price gets there. */
    fun zeroPrice(day: LocalDate, from: Paise): Paise? =
        ExpiryPayoff(counting(day)).pricesWherePayoffEquals(-fixed(day)).filter { it.value > 0 }.minByOrNull { abs(it.value - from.value) }

    private fun counting(day: LocalDate) = legs.filterNot { endedWorthless(it, day) }

    /** What no longer depends on the price on [day]. */
    private fun fixed(day: LocalDate): Paise =
        legs.filter { endedWorthless(it, day) }.fold(booked - openCharges) { sum, l -> sum + l.pnlAt(Paise.ZERO) }

    private fun endedWorthless(l: Leg, day: LocalDate) =
        l.instrument.type.isOption && l.signedQty > 0 && l.instrument.expiry?.isBefore(day) == true
}

/** Where HAL could be on [date], from its past moves over the same number of trading days. A range of what happened, not a forecast. */
data class AheadDay(
    val date: LocalDate,
    val sessions: Int,
    /** Prices with a tenth of the past outcomes below, half below, and a tenth above. */
    val low: Paise,
    val mid: Paise,
    val high: Paise,
    /** Share of past outcomes ending below the exit price, 0 to 100; null without an exit. */
    val belowExitPct: Int?,
    /** Where the whole result is back to zero; null if no price gets there. */
    val zeroPrice: Paise?,
    /** Share of past outcomes ending at [zeroPrice] or past it, 0 to 100. */
    val zeroPct: Int?,
)

enum class AheadKind { OPTIONS_END, FUTURES_END, BUDGET, RESULTS_DUE }

/** A date worth knowing before the last open contract ends. [types] names the contracts that end. */
data class AheadEvent(val date: LocalDate, val kind: AheadKind, val types: Set<InstrumentType> = emptySet())

object Ahead {
    /** Fewer past stretches than this say too little to show. */
    const val MIN_SAMPLES = 200
    private const val LOW = 10.0
    private const val MIDDLE = 50.0
    private const val HIGH = 90.0
    private const val PCT = 100.0

    /**
     * One entry for each of [dates] after [lastClose], from split-adjusted daily [closes] ending that day. [exit] is the closing price
     * the owner gets out below. Overlapping stretches are used, so they are fewer independent cases than their number suggests.
     */
    @Suppress("LongParameterList")
    fun of(
        closes: List<Double>, lastClose: LocalDate, price: Paise, book: AheadBook, dates: List<LocalDate>,
        holidays: Map<LocalDate, String>?, exit: Paise?,
    ): List<AheadDay> = dates.distinct().sorted().filter { it.isAfter(lastClose) }.mapNotNull { date ->
        val n = generateSequence(lastClose.plusDays(1)) { it.plusDays(1) }.takeWhile { !it.isAfter(date) }.count { MarketCalendar.isTradingDay(it, holidays) }
        val ends = (n until closes.size).map { price.rupees * closes[it] / closes[it - n] }.sorted()
        if (n == 0 || ends.size < MIN_SAMPLES) return@mapNotNull null
        fun at(p: Double) = Paise.ofRupees(MoveRanges.percentile(ends, p)!!)
        fun share(match: (Double) -> Boolean) = (ends.count(match) * PCT / ends.size).roundToInt()
        val zero = book.zeroPrice(date, price)
        AheadDay(date, n, at(LOW), at(MIDDLE), at(HIGH),
            belowExitPct = exit?.let { e -> share { it < e.rupees } },
            zeroPrice = zero,
            zeroPct = zero?.let { z -> share { if (z >= price) it >= z.rupees else it <= z.rupees } })
    }

    /** Contract ends, Budget day (1 February by custom) and the legal deadline for results not yet stored, up to the last contract's end. */
    fun events(today: LocalDate, legs: List<Leg>, latestResults: YearMonth?): List<AheadEvent> {
        val byEnd = legs.filter { it.instrument.expiry?.isBefore(today) == false }.groupBy { it.instrument.expiry!! }
        val last = byEnd.keys.maxOrNull() ?: return emptyList()
        val ends = byEnd.map { (date, ls) ->
            val types = ls.map { it.instrument.type }.toSet()
            AheadEvent(date, if (InstrumentType.FUTURE in types) AheadKind.FUTURES_END else AheadKind.OPTIONS_END, types)
        }
        val budgets = (today.year..last.year).map { AheadEvent(LocalDate.of(it, Month.FEBRUARY, 1), AheadKind.BUDGET) }
        val results = generateSequence(FinancialsFreshness.latestDue(today)) { it.plusMonths(QUARTER) }
            .takeWhile { it < YearMonth.from(last) }
            .filter { latestResults == null || it > latestResults }
            .map { AheadEvent(FinancialsFreshness.dueBy(it), AheadKind.RESULTS_DUE) }
        return (ends + budgets + results).filter { !it.date.isBefore(today) && !it.date.isAfter(last) }.sortedBy { it.date }
    }

    private const val QUARTER = 3L
}
