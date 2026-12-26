package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import kotlin.math.abs

/**
 * "Where you stand": the book's exact P&L at expiry, before charges, at the few HAL prices that matter to it, highest
 * price first. Prices more than [BAND_PCT]% away are left out, except the nearest break-even, the price that recovers every
 * loss and the price where the loss stops, which are always worth seeing. Read only.
 */
class PriceLadder private constructor(val rungs: List<Rung>, val maxLoss: Bound, val floor: Floor) {

    sealed interface Mark {
        /** P&L there equals the realised loss still to recover. */
        data object Recovered : Mark
        data object BreakEven : Mark
        data class Entry(val instrument: Instrument, val signedQty: Int) : Mark
        data object Now : Mark
        data object Warning : Mark
        /** An option you hold starts to pay off beyond this strike. */
        data class Strike(val instrument: Instrument) : Mark
        /** The worst result, reached at this price. */
        data object Worst : Mark
    }

    /** One price; [marks] has more than one entry when two of them fall on the same price. */
    data class Rung(val price: Paise, val pnl: Paise, val marks: List<Mark>)

    /** What happens to the loss beyond the worst rung. */
    enum class Floor {
        /** Falling further loses no more: the puts (or the option premium) cap it. */
        STOPS_BELOW,
        /** The worst result is at this price or higher prices, or between two strikes. */
        STOPS_ELSEWHERE,
        /** The loss keeps growing until HAL reaches zero. */
        GROWS_TO_ZERO,
        /** The loss keeps growing as HAL rises. */
        NO_LIMIT_UP,
        /** No price gives a loss. */
        NO_LOSS,
    }

    companion object {
        const val BAND_PCT = 25

        /**
         * Null with no legs or no price. [recovery] are the prices at which the realised loss is recovered, [warning] the trend
         * rule's warning line, and [toRecover] that loss as a positive amount. Prices are whole paise, so the P&L there can be a
         * rupee off: the break-even line is exactly zero and the recovery line exactly [toRecover]. [legs] must all be HAL legs that have not expired.
         */
        fun of(
            legs: List<Leg>, now: Paise?, recovery: List<Paise> = emptyList(), warning: Paise? = null, toRecover: Paise? = null,
        ): PriceLadder? {
            if (legs.isEmpty() || now == null || now.value <= 0) return null
            val payoff = ExpiryPayoff(legs)
            val worst = payoff.maxLoss()
            val worstPrice = worstPrice(payoff, legs, worst)
            val floor = floorOf(payoff, worst, worstPrice)
            val marks = buildList {
                add(now to Mark.Now)
                nearest(recovery, now)?.let { add(it to Mark.Recovered) }
                addAll(breakEvens(payoff, now).map { it to Mark.BreakEven })
                addAll(legs.filter { it.isLinear }.map { Paise.ofRupees(it.avgPriceRupees) to Mark.Entry(it.instrument, it.signedQty) })
                warning?.let { add(it to Mark.Warning) }
                addAll(strikes(legs, now, worstPrice, floor))
                worstPrice?.let { add(it to Mark.Worst) }
            }
            val rungs = marks.groupBy({ it.first }, { it.second }).map { (p, m) -> Rung(p, pnlFor(m, toRecover) ?: payoff.at(p), m.distinct()) }
                .sortedByDescending { it.price }
            return PriceLadder(rungs, worst, floor)
        }

        private fun near(p: Paise, now: Paise) = abs(p.value - now.value) * PCT <= now.value * BAND_PCT

        private fun breakEvens(payoff: ExpiryPayoff, now: Paise): List<Paise> {
            val all = payoff.breakEvens()
            return all.filter { near(it, now) }.ifEmpty { listOfNotNull(nearest(all, now)) }
        }

        /** Strikes of options held. Below the price where the loss stops the P&L gets no worse, so a lower strike adds nothing there. */
        private fun strikes(legs: List<Leg>, now: Paise, worst: Paise?, floor: Floor): List<Pair<Paise, Mark>> =
            legs.filter { !it.isLinear && it.signedQty > 0 }.mapNotNull { l -> l.instrument.strike?.let { it to Mark.Strike(l.instrument) } }
                .filter { (k, _) -> near(k, now) && k != worst && (floor != Floor.STOPS_BELOW || worst == null || k > worst) }

        private fun pnlFor(marks: List<Mark>, toRecover: Paise?): Paise? =
            if (Mark.BreakEven in marks) Paise.ZERO else toRecover?.takeIf { Mark.Recovered in marks }

        /** The highest strike with the worst result; null when the worst is at zero, has no limit, or is no loss. */
        private fun worstPrice(payoff: ExpiryPayoff, legs: List<Leg>, worst: Bound): Paise? {
            if (worst !is Bound.Finite || worst.amount.value >= 0) return null
            return legs.mapNotNull { it.instrument.strike }.filter { payoff.at(it) == worst.amount }.maxOrNull()
        }

        private fun floorOf(payoff: ExpiryPayoff, worst: Bound, at: Paise?): Floor = when {
            worst is Bound.Unbounded -> Floor.NO_LIMIT_UP
            worst is Bound.Finite && worst.amount.value >= 0 -> Floor.NO_LOSS
            at == null -> Floor.GROWS_TO_ZERO
            payoff.at(at + STEP) > payoff.at(at) -> Floor.STOPS_BELOW
            else -> Floor.STOPS_ELSEWHERE
        }

        private fun nearest(prices: List<Paise>, now: Paise) = prices.minByOrNull { abs(it.value - now.value) }

        private val Leg.isLinear get() = instrument.type == InstrumentType.FUTURE || instrument.type == InstrumentType.EQUITY
        private val STEP = Paise(100)
        private const val PCT = 100L
    }
}
