package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Portfolio P&L across price scenarios.
 *
 * - Expiry values are exact payoffs.
 * - "Now" and "+7 days" values are theoretical Black-76 estimates. Each option's volatility is
 *   implied from its current market price (sticky-strike assumption). If an option has no market
 *   price, theoretical values are not produced (null) rather than guessed.
 */
object StressTest {

    val DEFAULT_MOVES = listOf(-20, -15, -10, -5, 0, 5, 10, 15, 20)
    const val DEFAULT_RATE = 0.065

    data class Row(
        val movePct: Int,
        val underlying: Paise,
        val expiryPnl: Paise,
        val nowPnl: Paise?,
        val sevenDayPnl: Paise?,
    )

    data class Result(
        val rows: List<Row>,
        val impliedVols: Map<String, Double?>,
        val theoreticalAvailable: Boolean,
        val assumptions: List<String>,
    )

    fun run(
        legs: List<Leg>,
        underlyingPrice: Paise,
        prices: Map<String, Paise>,
        today: LocalDate,
        rate: Double = DEFAULT_RATE,
        moves: List<Int> = DEFAULT_MOVES,
    ): Result {
        val payoff = ExpiryPayoff(legs)
        val f0 = underlyingPrice.rupees
        val model = model(legs, underlyingPrice, prices, today, rate)
        val ivs = model.impliedVols
        val theoretical = model.theoreticalAvailable
        fun valueAt(f: Double, daysForward: Long): Paise? = model.valueAt(f, daysForward)

        val rows = moves.map { m ->
            val s = Paise.ofRupees(f0 * (100 + m) / 100.0)
            Row(m, s, payoff.at(s), valueAt(s.rupees, 0), valueAt(s.rupees, 7))
        }
        val notes = buildList {
            add("Expiry values are exact settlement payoffs.")
            add("Now and +7 day values are Black-76 estimates at ${"%.2f".format(Locale.ROOT, rate * 100)}% rate " +
                "with each option's current implied volatility held constant.")
            add("Shares and futures move one-for-one with the underlying, keeping today's price gap to it.")
            if (!theoretical) add("Theoretical values unavailable: at least one option has no usable market price.")
            if (payoff.mixedExpiries) add("Legs expire on different dates; expiry values assume one common settlement price.")
        }
        return Result(rows, ivs, theoretical, notes)
    }

    /**
     * Black-76 value of [legs] at any underlying price and number of days ahead, with each option's
     * volatility implied from its current market price and then held fixed (sticky strike).
     * [valueAt] is null when any option has no usable market price; nothing is guessed.
     */
    class Model internal constructor(
        private val legs: List<Leg>,
        val impliedVols: Map<String, Double?>,
        private val today: LocalDate,
        private val rate: Double,
        /** Today's price gap of each share or futures leg to the underlying, held fixed (for example next month's carry). */
        private val basis: Map<String, Double> = emptyMap(),
    ) {
        val theoreticalAvailable: Boolean = impliedVols.values.all { it != null }

        fun valueAt(f: Double, daysForward: Long): Paise? {
            if (!theoreticalAvailable) return null
            return legs.fold(Paise.ZERO) { acc, l -> acc + legPnl(l, f, daysForward)!! }
        }

        /**
         * P&L of one leg if the underlying is at [f] after [daysForward] days: shares and futures at [f] plus their
         * basis; options by Black-76. Null for an option with no usable market price.
         */
        fun legPnl(l: Leg, f: Double, daysForward: Long): Paise? {
            val unit: Paise = when (l.instrument.type) {
                InstrumentType.EQUITY, InstrumentType.FUTURE -> Paise.ofRupees(f + (basis[l.instrument.key] ?: 0.0))
                InstrumentType.CALL, InstrumentType.PUT -> {
                    val vol = impliedVols[l.instrument.key] ?: return null
                    val years = yearsTo(l.instrument.expiry!!, today.plusDays(daysForward))
                    Paise.ofRupees(Black76.price(l.instrument.type == InstrumentType.CALL, f, l.instrument.strike!!.rupees, years, vol, rate))
                }
            }
            return l.pnlAt(unit)
        }
    }

    fun model(legs: List<Leg>, underlyingPrice: Paise, prices: Map<String, Paise>, today: LocalDate, rate: Double = DEFAULT_RATE): Model {
        val f0 = underlyingPrice.rupees
        val ivs = legs.filter { it.instrument.type.isOption }.associate { l ->
            val px = prices[l.instrument.key]
            val years = yearsTo(l.instrument.expiry!!, today)
            l.instrument.key to px?.let {
                Black76.impliedVol(l.instrument.type == InstrumentType.CALL, it.rupees, f0, l.instrument.strike!!.rupees, years, rate)
            }
        }
        val basis = legs.filter { !it.instrument.type.isOption }.mapNotNull { l ->
            prices[l.instrument.key]?.let { l.instrument.key to (it.rupees - f0) }
        }.toMap()
        return Model(legs, ivs, today, rate, basis)
    }

    /** Calendar-day time to expiry in years, measured to the 15:30 close on expiry day. */
    fun yearsTo(expiry: LocalDate, from: LocalDate): Double {
        val days = ChronoUnit.DAYS.between(from, expiry)
        return if (days < 0) 0.0 else (days + 0.25) / 365.0
    }
}
