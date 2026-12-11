package `in`.smkt.halatlas.core.risk

import `in`.smkt.halatlas.core.market.InstrumentType
import `in`.smkt.halatlas.core.money.Paise
import `in`.smkt.halatlas.core.money.sumOfPaise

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
) {
    companion object {
        /** [prices] maps instrument key to current unit price. */
        fun of(legs: List<Leg>, prices: Map<String, Paise>): HedgeAnalysis {
            val exposure = legs.filter { it.instrument.type == InstrumentType.FUTURE || it.instrument.type == InstrumentType.EQUITY }
                .sumOf { it.signedQty }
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
