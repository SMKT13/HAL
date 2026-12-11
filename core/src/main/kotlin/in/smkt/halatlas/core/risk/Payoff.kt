package `in`.smkt.halatlas.core.risk

import `in`.smkt.halatlas.core.accounting.Position
import `in`.smkt.halatlas.core.market.Instrument
import `in`.smkt.halatlas.core.market.InstrumentType
import `in`.smkt.halatlas.core.money.Paise
import kotlin.math.abs

/**
 * A leg used for risk calculations. [signedQty] is positive for long, negative for short.
 * [cost] is the exact open cost: paid for longs, received for shorts (always >= 0).
 */
data class Leg(val instrument: Instrument, val signedQty: Int, val cost: Paise) {
    init { require(signedQty != 0) }
    val qty: Int get() = abs(signedQty)
    val avgPriceRupees: Double get() = cost.value / 100.0 / qty

    /** P&L of this leg if it is closed at [unitPrice]. */
    fun pnlAt(unitPrice: Paise): Paise {
        val mv = unitPrice * qty
        return if (signedQty > 0) mv - cost else cost - mv
    }

    companion object {
        fun from(p: Position) = Leg(p.instrument, p.netQty, p.openCost)
    }
}

sealed interface Bound {
    data class Finite(val amount: Paise, val atPrice: Paise) : Bound
    data object Unbounded : Bound
}

/**
 * Exact expiry payoff of a set of legs on one underlying. The payoff is piecewise linear in the
 * settlement price with kinks at option strikes, so break-evens and extremes are found exactly.
 * If legs expire on different dates, the result assumes they all settle at the same price, and
 * [mixedExpiries] is true so the UI can say so.
 */
class ExpiryPayoff(val legs: List<Leg>) {

    val mixedExpiries: Boolean = legs.mapNotNull { it.instrument.expiry }.toSet().size > 1

    private val strikes: List<Long> = legs.mapNotNull { it.instrument.strike?.value }.distinct().sorted()

    /** P&L of the whole structure if the underlying settles at [s]. */
    fun at(s: Paise): Paise = legs.fold(Paise.ZERO) { acc, l -> acc + l.pnlAt(l.instrument.intrinsicAt(s)) }

    /** d(payoff)/dS in units for S above every strike. */
    private val slopeAbove: Long = legs.sumOf { l ->
        when (l.instrument.type) {
            InstrumentType.EQUITY, InstrumentType.FUTURE, InstrumentType.CALL -> l.signedQty.toLong()
            InstrumentType.PUT -> 0L
        }
    }

    private val checkpoints: List<Long> get() = (listOf(0L) + strikes).distinct()

    fun maxLoss(): Bound {
        if (slopeAbove < 0) return Bound.Unbounded
        val worst = checkpoints.minBy { at(Paise(it)).value }
        val v = at(Paise(worst))
        return Bound.Finite(if (v.value < 0) v else Paise.ZERO, Paise(worst))
    }

    fun maxProfit(): Bound {
        if (slopeAbove > 0) return Bound.Unbounded
        val best = checkpoints.maxBy { at(Paise(it)).value }
        return Bound.Finite(at(Paise(best)), Paise(best))
    }

    /**
     * Settlement prices at which the payoff equals [target] (0 = break-even).
     * Returned in ascending order, rounded to the nearest paisa.
     */
    fun pricesWherePayoffEquals(target: Paise = Paise.ZERO): List<Paise> {
        val pts = checkpoints
        val out = mutableListOf<Paise>()
        fun f(x: Long) = at(Paise(x)).value - target.value
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            val fa = f(a); val fb = f(b)
            if (fa == 0L) out += Paise(a)
            if (fa != 0L && fb != 0L && (fa < 0) != (fb < 0)) out += Paise(a + Math.round((-fa).toDouble() * (b - a) / (fb - fa)))
        }
        val last = pts.last()
        val fl = f(last)
        if (fl == 0L) out += Paise(last)
        else if (slopeAbove != 0L && (fl < 0) == (slopeAbove > 0)) {
            // Beyond the last kink the payoff is linear with slope [slopeAbove] units per rupee-unit.
            out += Paise(last + Math.round((-fl).toDouble() / slopeAbove))
        }
        return out.distinct()
    }

    fun breakEvens(): List<Paise> = pricesWherePayoffEquals(Paise.ZERO)
}
