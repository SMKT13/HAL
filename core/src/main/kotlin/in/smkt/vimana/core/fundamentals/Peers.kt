package `in`.smkt.vimana.core.fundamentals

import `in`.smkt.vimana.core.market.Candle
import java.time.LocalDate
import java.time.ZoneId

/**
 * One row of the defence peers table. Every value comes from Upstox (quotes, daily candles, key ratios);
 * null means Unavailable. Market cap has no permitted per-company source, so it stays null.
 */
data class PeerRow(
    val symbol: String,
    val price: Double?,
    val dayPct: Double?,
    val yearPct: Double?,
    val marketCapCr: Double?,
    val pe: Double?,
    val roe: Double?,
    val isHal: Boolean,
)

enum class PeerSort(val label: String, val value: (PeerRow) -> Comparable<*>?) {
    SYMBOL("Stock", { it.symbol }),
    PRICE("Price", { it.price }),
    DAY("1D %", { it.dayPct }),
    YEAR("1Y %", { it.yearPct }),
    MCAP("Mkt cap", { it.marketCapCr }),
    PE("P/E", { it.pe }),
    ROE("ROE %", { it.roe }),
}

object Peers {
    val SYMBOLS = listOf("HAL", "BEL", "MAZDOCK", "SOLARINDS", "BDL", "COCHINSHIP")
    private const val YEAR_DAYS = 365L
    /** The 1Y base must be a close within this many days before the date a year ago (weekends, holidays). */
    private const val BASE_SLACK_DAYS = 7L
    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    /**
     * 1Y % = (last price − close a year ago) ÷ close a year ago × 100, using the last stored daily close on or
     * before [today] − 365 days. Null if no close falls within a week of that date.
     */
    fun yearChange(daily: List<Candle>, last: Double?, today: LocalDate): Double? {
        val target = today.minusDays(YEAR_DAYS)
        val base = daily.filter { val d = it.time.atZone(IST).toLocalDate(); !d.isAfter(target) && !d.isBefore(target.minusDays(BASE_SLACK_DAYS)) }
            .maxByOrNull { it.time }?.close
        return if (last != null && base != null && base > 0) (last - base) / base * PCT else null
    }

    /** Sorted by [by]; Unavailable values always go last, whatever the direction. */
    @Suppress("UNCHECKED_CAST")
    fun sort(rows: List<PeerRow>, by: PeerSort, descending: Boolean): List<PeerRow> {
        val (known, missing) = rows.partition { by.value(it) != null }
        val cmp = compareBy<PeerRow> { by.value(it) as Comparable<Any> }
        return known.sortedWith(if (descending) cmp.reversed() else cmp) + missing
    }

    private const val PCT = 100.0
}
