package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The payoff picture for a set of legs on HAL: P&L at expiry (exact) and on a chosen day before it
 * (Black-76 estimate, null when an option has no market price), across a band of prices around the
 * current one. Read only; nothing here is stored or traded.
 */
class PayoffCurve private constructor(
    val legs: List<Leg>,
    val current: Paise,
    val today: LocalDate,
    private val model: StressTest.Model,
    /** Charges already paid to open these legs; not part of the payoff, but real money when working out loss left. */
    val openCharges: Paise,
) {
    private val payoff = ExpiryPayoff(legs)

    /** Days from today to the nearest leg expiry; 0 for a book with no expiring legs. */
    val daysToExpiry: Long = legs.mapNotNull { it.instrument.expiry }.minOrNull()
        ?.let { ChronoUnit.DAYS.between(today, it).coerceAtLeast(0) } ?: 0

    val breakEvens: List<Paise> get() = payoff.breakEvens()
    val maxLoss: Bound get() = payoff.maxLoss()
    val maxProfit: Bound get() = payoff.maxProfit()
    val mixedExpiries: Boolean get() = payoff.mixedExpiries
    val estimateAvailable: Boolean get() = model.theoreticalAvailable

    data class Point(val price: Paise, val expiry: Paise, val onDay: Paise?)

    /** P&L if HAL is at [price] on expiry. */
    fun atExpiry(price: Paise): Paise = payoff.at(price)

    /**
     * P&L if HAL is at [price] after [daysAhead] days. Before the nearest expiry: the Black-76 estimate (null if
     * unavailable). From the nearest expiry on, legs that have expired settle exactly; legs expiring later (a
     * calendar book) keep their estimated value, so their time value is not dropped. If a later option has no
     * price, it is shown at its exact settlement value instead, as the screen notes.
     */
    fun on(price: Paise, daysAhead: Long): Paise? = when {
        daysAhead < daysToExpiry -> model.valueAt(price.rupees, daysAhead)
        !mixedExpiries -> payoff.at(price)
        else -> afterNearExpiry(price, daysAhead)
    }

    private fun afterNearExpiry(price: Paise, daysAhead: Long): Paise {
        val day = today.plusDays(daysAhead)
        return legs.fold(Paise.ZERO) { acc, l ->
            val expired = l.instrument.expiry?.let { !day.isBefore(it) } ?: true
            val estimated = if (expired) null else model.legPnl(l, price.rupees, daysAhead)
            acc + (estimated ?: l.pnlAt(l.instrument.intrinsicAt(price)))
        }
    }

    /** [n] evenly spaced points from [lowPct] to [highPct] around the current price (−20 to +20 by default). */
    fun points(daysAhead: Long, lowPct: Int = -BAND, highPct: Int = BAND, n: Int = POINTS): List<Point> {
        require(n >= 2 && highPct > lowPct)
        val lo = current.rupees * (PCT + lowPct) / PCT
        val hi = current.rupees * (PCT + highPct) / PCT
        return (0 until n).map { i ->
            val p = Paise.ofRupees(lo + (hi - lo) * i / (n - 1))
            Point(p, payoff.at(p), on(p, daysAhead))
        }
    }

    companion object {
        const val BAND = 20
        const val POINTS = 81
        private const val PCT = 100.0

        /** Null when there are no legs or no current price: nothing to draw. */
        fun of(legs: List<Leg>, current: Paise?, prices: Map<String, Paise>, today: LocalDate, openCharges: Paise = Paise.ZERO): PayoffCurve? =
            if (legs.isEmpty() || current == null || current.value <= 0) null
            else PayoffCurve(legs, current, today, StressTest.model(legs, current, prices, today), openCharges)
    }
}

/**
 * What would be left of the lifetime loss after closing everything at a P&L of [pnl] (before charges). [remaining]
 * is the realised amount still to recover (zero or more); [openCharges] were paid when the legs were opened and are
 * booked when they close, so they are taken off. Closing charges are not known in advance and are not included.
 * Never below zero.
 */
fun lossLeftAfter(remaining: Paise, pnl: Paise, openCharges: Paise = Paise.ZERO): Paise =
    Paise((remaining.value - (pnl.value - openCharges.value)).coerceAtLeast(0))
