package `in`.smkt.halatlas.core.market

import `in`.smkt.halatlas.core.money.Paise
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

enum class InstrumentType { EQUITY, FUTURE, CALL, PUT;
    val isOption get() = this == CALL || this == PUT
}

/**
 * A tradable instrument. [key] uniquely identifies it across the app (database, quotes, accounting).
 * [lotSize] is informational (contract multiplier); all quantities in the app are in units (shares).
 */
data class Instrument(
    val underlying: String,
    val type: InstrumentType,
    val expiry: LocalDate? = null,
    val strike: Paise? = null,
    val lotSize: Int = 1,
) {
    init {
        require(underlying.isNotBlank())
        require(lotSize > 0)
        when (type) {
            InstrumentType.EQUITY -> require(expiry == null && strike == null) { "Equity has no expiry/strike" }
            InstrumentType.FUTURE -> require(expiry != null && strike == null) { "Future needs expiry, no strike" }
            InstrumentType.CALL, InstrumentType.PUT ->
                require(expiry != null && strike != null && strike.value > 0) { "Option needs expiry and strike" }
        }
    }

    val key: String
        get() = buildString {
            append(underlying.uppercase()).append(':').append(type.name)
            expiry?.let { append(':').append(it) }
            strike?.let { append(':').append(it.value) }
        }

    val label: String
        get() = when (type) {
            InstrumentType.EQUITY -> underlying
            InstrumentType.FUTURE -> "$underlying FUT ${expiry!!.dayOfMonth} ${expiry.month.name.take(3)}"
            InstrumentType.CALL, InstrumentType.PUT ->
                "$underlying ${strike!!.value / 100}${if (strike.value % 100 != 0L) "." + (strike.value % 100).toString().padStart(2, '0') else ""} " +
                    "${if (type == InstrumentType.CALL) "CE" else "PE"} ${expiry!!.dayOfMonth} ${expiry.month.name.take(3)}"
        }

    /** Value of one unit at expiry given the underlying settlement price. */
    fun intrinsicAt(underlyingPrice: Paise): Paise = when (type) {
        InstrumentType.EQUITY, InstrumentType.FUTURE -> underlyingPrice
        InstrumentType.CALL -> Paise(maxOf(0L, underlyingPrice.value - strike!!.value))
        InstrumentType.PUT -> Paise(maxOf(0L, strike!!.value - underlyingPrice.value))
    }
}

/** Where a value came from and when. Every market value shown in the app carries one. */
data class DataStamp(val source: String, val asOf: Instant) {
    fun ageAt(now: Instant): Duration = Duration.between(asOf, now)
    fun isStale(now: Instant, maxAge: Duration): Boolean = ageAt(now) > maxAge
}

data class Candle(
    val time: Instant,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val openInterest: Long? = null,
) {
    init {
        require(high >= low && high >= open && high >= close && low <= open && low <= close) { "Invalid OHLC at $time" }
        require(volume >= 0)
    }
}

data class Quote(
    val instrumentKey: String,
    val lastPrice: Paise,
    val previousClose: Paise?,
    val volume: Long?,
    val openInterest: Long?,
    val previousOpenInterest: Long?,
    val stamp: DataStamp,
) {
    val change: Paise? get() = previousClose?.let { lastPrice - it }
    val changePercent: Double? get() = previousClose?.takeIf { it.value != 0L }?.let { (lastPrice.value - it.value) * 100.0 / it.value }
}

/** One strike row of an option chain. Prices are null when the exchange reported no trade/quote. */
data class OptionChainRow(
    val strike: Paise,
    val callLtp: Paise?, val callOi: Long?, val callOiChange: Long?, val callVolume: Long?, val callIv: Double?,
    val putLtp: Paise?, val putOi: Long?, val putOiChange: Long?, val putVolume: Long?, val putIv: Double?,
)

data class OptionChain(
    val underlying: String,
    val expiry: LocalDate,
    val underlyingPrice: Paise,
    val lotSize: Int,
    val rows: List<OptionChainRow>,
    val stamp: DataStamp,
)

/** Quote keys for instruments that are not tradable through the portfolio (indices). */
object MarketKeys {
    const val UNDERLYING = "HAL"
    val SPOT = Instrument(UNDERLYING, InstrumentType.EQUITY).key
    const val NIFTY_50 = "INDEX:NIFTY 50"
    const val INDIA_VIX = "INDEX:INDIA VIX"
    fun isHalFuture(key: String) = key.startsWith("$UNDERLYING:${InstrumentType.FUTURE.name}:")
}
