package `in`.smkt.vimana.ui.plan

import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.Ahead
import `in`.smkt.vimana.core.planning.AheadBook
import `in`.smkt.vimana.core.planning.AheadDay
import `in`.smkt.vimana.core.planning.AheadEvent
import `in`.smkt.vimana.data.PortfolioState
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/** The whole HAL result on a day ahead at the low, middle and high of HAL's past range, lowest result first. */
internal data class ResultRange(val date: LocalDate, val low: Paise, val mid: Paise, val high: Paise)

/** Everything the Ahead view shows for the open HAL book. */
internal class AheadState(
    val book: AheadBook, val price: Paise, val days: List<AheadDay>, val events: List<AheadEvent>, val exit: Paise?,
    /** First stored daily price the range is worked out from. */
    val since: LocalDate?,
    /** The day the slider asks about: the last open contract's end. */
    val last: LocalDate,
    /** An expired contract is still waiting for its settlement entry, so it is in no figure here. */
    val unsettled: Boolean,
) {
    val ranges: List<ResultRange> = days.map { d ->
        val (low, high) = listOf(book.resultAt(d.low, d.date), book.resultAt(d.high, d.date)).sorted()
        ResultRange(d.date, low, book.resultAt(d.mid, d.date), high)
    }

    /** Prices the slider covers, in whole tens: 25% down to 35% up, stretched to reach the price that brings the result to zero. */
    val sliderPrices: ClosedFloatingPointRange<Float> = run {
        val zero = days.lastOrNull()?.zeroPrice ?: book.zeroPrice(last, price)
        val low = minOf(price.rupees * SLIDER_LOW, zero?.rupees?.times(1 - SLIDER_ROOM) ?: price.rupees).coerceAtLeast(price.rupees * SLIDER_MIN)
        val high = maxOf(price.rupees * SLIDER_HIGH, zero?.rupees?.times(1 + SLIDER_ROOM) ?: price.rupees).coerceAtMost(price.rupees * SLIDER_MAX)
        tens(low)..tens(high)
    }
}

internal fun tens(rupees: Double): Float = (rupees / TEN).roundToInt() * TEN.toFloat()

/** Null without an open HAL contract or a HAL price. */
internal fun aheadOf(p: PortfolioState?, h: PriceHistory?, holidays: Map<LocalDate, String>?, exit: Paise?, results: YearMonth?): AheadState? {
    val curve = p?.payoff
    val ends = curve?.legs.orEmpty().mapNotNull { it.instrument.expiry }.distinct().sorted()
    val price = p?.spotPrice ?: p?.underlyingPrice
    if (curve == null || price == null || ends.isEmpty()) return null
    val book = AheadBook(curve.legs, p.summary.lifetimeRealised, curve.openCharges)
    val days = h?.let { Ahead.of(it.bars.map { b -> b.close }, it.to, price, book, ends, holidays, exit) }.orEmpty()
    return AheadState(book, price, days, Ahead.events(p.today, curve.legs, results), exit, h?.from, ends.last(), p.expiredOpen.isNotEmpty())
}

private const val TEN = 10
private const val SLIDER_LOW = 0.75
private const val SLIDER_HIGH = 1.35
private const val SLIDER_ROOM = 0.03
private const val SLIDER_MIN = 0.4
private const val SLIDER_MAX = 1.8
