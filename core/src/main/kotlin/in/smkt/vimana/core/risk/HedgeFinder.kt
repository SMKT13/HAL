package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.OptionChain
import `in`.smkt.vimana.core.money.Paise
import kotlin.math.abs
import kotlin.math.ceil
import java.time.LocalDate
import java.util.Locale

/**
 * Suggests up to three protective-option alternatives for the current directional exposure,
 * using only strikes that have a real traded price in the supplied option chain.
 */
object HedgeFinder {

    data class Alternative(
        val label: String,
        val instrument: Instrument,
        val premiumPerUnit: Paise,
        val qty: Int,
        val cost: Paise,
        /** Strike as % distance from the current underlying (negative = below). */
        val protectionDistancePct: Double,
        val coveragePct: Double,
        val breakEvens: List<Paise>,
        val maxExpiryLoss: Bound,
        /** Max-loss improvement versus the portfolio without this hedge, at a 20% adverse move. */
        val lossAtAdverse20Before: Paise,
        val lossAtAdverse20After: Paise,
        val tradeOff: String,
    )

    data class Result(val alternatives: List<Alternative>, val reason: String?, val assumptions: List<String>)

    /**
     * The expiry to look for hedges in: the first of [available] that lasts as long as the futures in [baseLegs], because a
     * put that ends earlier leaves them unprotected. Shares have no expiry, so the nearest will do. Null when none fits.
     */
    fun expiryFor(baseLegs: List<Leg>, available: Collection<LocalDate>): LocalDate? {
        val last = baseLegs.mapNotNull { it.instrument.expiry }.maxOrNull()
        return available.filter { last == null || !it.isBefore(last) }.minOrNull()
    }

    private fun tradeOff(label: String, distancePct: Double) = when (label) {
        "Close protection" -> "Highest premium; protection starts closest to the current price."
        "Balanced" -> "Moderate premium; you absorb the first ~${"%.1f".format(Locale.ROOT, abs(distancePct))}% of an adverse move."
        else -> "Cheapest; protects only against a large move, so the maximum loss is higher."
    }

    private fun noChain(baseLegs: List<Leg>): String {
        val until = baseLegs.mapNotNull { it.instrument.expiry }.maxOrNull()?.let { " that last until $it" }.orEmpty()
        return "No stored prices for options$until, so no hedge can be priced. Refresh on Market."
    }

    /** Far months trade less: without volume today a strike's price is from an earlier day. */
    private fun notTradedToday(chain: OptionChain, puts: Boolean): Set<Paise> =
        chain.rows.filter { ((if (puts) it.putVolume else it.callVolume) ?: 0L) == 0L }.map { it.strike }.toSet()

    /**
     * [baseLegs] are the legs to protect (typically the futures position, excluding existing hedges,
     * so alternatives can be compared with the current hedge). Quantities are rounded up to whole lots.
     */
    fun suggest(baseLegs: List<Leg>, chain: OptionChain?): Result {
        val exposure = baseLegs.filter { it.instrument.type == InstrumentType.FUTURE || it.instrument.type == InstrumentType.EQUITY }.sumOf { it.signedQty }
        if (exposure == 0) return Result(emptyList(), "No directional futures exposure to hedge.", emptyList())
        if (chain == null) return Result(emptyList(), noChain(baseLegs), emptyList())
        val long = exposure > 0
        val type = if (long) InstrumentType.PUT else InstrumentType.CALL
        val spot = chain.underlyingPrice
        val lots = ceil(abs(exposure).toDouble() / chain.lotSize).toInt()
        val qty = lots * chain.lotSize

        // Only out-of-the-money / at-the-money strikes with a real price.
        val candidates = chain.rows.mapNotNull { r ->
            val px = if (long) r.putLtp else r.callLtp
            if (px == null || px.value <= 0) return@mapNotNull null
            val distance = (r.strike.value - spot.value) * 100.0 / spot.value
            if (long && distance > 0.5 || !long && distance < -0.5) return@mapNotNull null
            Triple(r.strike, px, distance)
        }
        if (candidates.isEmpty()) return Result(emptyList(), "No priced ${if (long) "put" else "call"} strikes near the money in the ${chain.expiry} chain.", emptyList())

        val quiet = notTradedToday(chain, long)
        val targets = listOf("Close protection" to 2.5, "Balanced" to 5.0, "Low cost" to 8.0)
        val used = mutableSetOf<Long>()
        val before = ExpiryPayoff(baseLegs)
        val adverse = Paise.ofRupees(spot.rupees * if (long) 0.8 else 1.2)
        val beforeLoss = before.at(adverse)

        val alts = targets.mapNotNull { (label, dist) ->
            val pick = candidates.filter { it.first.value !in used }
                .minByOrNull { abs(abs(it.third) - dist) } ?: return@mapNotNull null
            used += pick.first.value
            val inst = Instrument(chain.underlying, type, chain.expiry, pick.first, chain.lotSize)
            val leg = Leg(inst, qty, pick.second * qty)
            val after = ExpiryPayoff(baseLegs + leg)
            val coverage = minOf(100.0, qty * 100.0 / abs(exposure))
            Alternative(
                label = label,
                instrument = inst,
                premiumPerUnit = pick.second,
                qty = qty,
                cost = leg.cost,
                protectionDistancePct = pick.third,
                coveragePct = coverage,
                breakEvens = after.breakEvens(),
                maxExpiryLoss = after.maxLoss(),
                lossAtAdverse20Before = beforeLoss,
                lossAtAdverse20After = after.at(adverse),
                tradeOff = tradeOff(label, pick.third) + if (pick.first in quiet) " Not traded today, so this price may be old." else "",
            )
        }.sortedBy { abs(it.protectionDistancePct) }

        return Result(
            alts,
            if (alts.isEmpty()) "No suitable strikes." else null,
            listOf(
                "Prices are last traded prices from the ${chain.expiry} chain at ${chain.stamp.asOf} (${chain.stamp.source}).",
                "Quantity rounded up to $lots lot(s) of ${chain.lotSize}.",
                "Expiry figures assume the hedge and the position settle at the same price.",
                "Charges are not included.",
            ),
        )
    }
}
