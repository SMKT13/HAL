package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.money.sumOfPaise
import java.time.LocalDate

/** From the day after [hedgeEnds], [unprotectedQty] units have no hedge, until [until] (null for shares, which do not expire). */
data class HedgeGap(val hedgeEnds: LocalDate, val unprotectedQty: Int, val until: LocalDate?)

/**
 * Hedge view of a portfolio on one underlying.
 *
 * Exposure is the net futures/equity quantity. For a net long exposure, long puts are the hedge;
 * for a net short exposure, long calls are. Short options are not counted as protection.
 */
data class HedgeAnalysis(
    val exposureQty: Int,
    val hedgedQty: Int,
    val unhedgedQty: Int,
    /** 0..100; null when there is no directional exposure. */
    val coveragePct: Double?,
    val hedgePremium: Paise,
    /** Current market value of the hedge legs; null if a hedge leg has no price. */
    val hedgeValue: Paise?,
    val maxExpiryLoss: Bound,
    val breakEvens: List<Paise>,
    /** Extra loss from the current valuation to the worst expiry outcome; null if unpriced or unbounded. */
    val conditionalDownside: Paise?,
    val mixedExpiries: Boolean,
    /** Set when some of the hedge expires before the position it protects. */
    val gap: HedgeGap? = null,
) {
    companion object {
        /**
         * The first hedge expiry after which more futures or shares are unprotected than today. Without it a put that ends a
         * month before the future still reads as full coverage.
         */
        private fun gapOf(linear: List<Leg>, hedge: List<Leg>, sign: Int, unhedgedNow: Int): HedgeGap? =
            hedge.mapNotNull { it.instrument.expiry }.distinct().sorted().firstNotNullOfOrNull { end ->
                fun outlasts(l: Leg) = l.instrument.expiry?.isAfter(end) != false
                val left = linear.filter(::outlasts)
                val open = left.sumOf { it.signedQty } * sign - hedge.filter(::outlasts).sumOf { it.qty }
                if (open <= maxOf(unhedgedNow, 0)) null
                else HedgeGap(end, open, left.map { it.instrument.expiry }.let { d -> if (null in d) null else d.filterNotNull().max() })
            }

        private fun linearOf(legs: List<Leg>) =
            legs.filter { it.instrument.type == InstrumentType.FUTURE || it.instrument.type == InstrumentType.EQUITY }

        /** [prices] maps instrument key to current unit price. */
        fun of(legs: List<Leg>, prices: Map<String, Paise>): HedgeAnalysis {
            val linear = linearOf(legs)
            val exposure = linear.sumOf { it.signedQty }
            val hedgeType = if (exposure >= 0) InstrumentType.PUT else InstrumentType.CALL
            val hedgeLegs = if (exposure == 0) emptyList() else legs.filter { it.instrument.type == hedgeType && it.signedQty > 0 }
            val protection = hedgeLegs.sumOf { it.qty }
            val absExp = kotlin.math.abs(exposure)
            val hedged = minOf(protection, absExp)
            val payoff = ExpiryPayoff(legs)
            val maxLoss = payoff.maxLoss()
            val currentPnl: Paise? = legs.fold<Leg, Paise?>(Paise.ZERO) { acc, l ->
                val px = prices[l.instrument.key]
                if (acc == null || px == null) null else acc + l.pnlAt(px)
            }
            val downside = if (maxLoss is Bound.Finite && currentPnl != null) {
                val d = currentPnl - maxLoss.amount
                if (d.value > 0) d else Paise.ZERO
            } else null
            val hedgeValue = if (hedgeLegs.all { prices[it.instrument.key] != null })
                hedgeLegs.sumOfPaise { prices[it.instrument.key]!! * it.qty } else null
            return HedgeAnalysis(
                exposureQty = exposure,
                hedgedQty = hedged,
                unhedgedQty = absExp - hedged,
                coveragePct = if (absExp == 0) null else hedged * 100.0 / absExp,
                hedgePremium = hedgeLegs.sumOfPaise { it.cost },
                hedgeValue = hedgeValue,
                maxExpiryLoss = maxLoss,
                breakEvens = payoff.breakEvens(),
                conditionalDownside = downside,
                mixedExpiries = payoff.mixedExpiries,
                gap = if (exposure == 0) null else gapOf(linear, hedgeLegs, Integer.signum(exposure), absExp - hedged),
            )
        }
    }
}

/**
 * Settlement price at which lifetime net P&L returns to zero, assuming the current structure
 * is held to expiry. [lifetimeRealised] is the realised P&L so far (negative for a loss).
 */
fun recoveryPrices(legs: List<Leg>, lifetimeRealised: Paise): List<Paise> =
    ExpiryPayoff(legs).pricesWherePayoffEquals(-lifetimeRealised)
