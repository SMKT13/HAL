package `in`.smkt.halatlas.core

import `in`.smkt.halatlas.core.market.Instrument
import `in`.smkt.halatlas.core.market.InstrumentType
import `in`.smkt.halatlas.core.money.Paise
import java.time.LocalDate

object Fixtures {
    val EXPIRY: LocalDate = LocalDate.of(2026, 12, 29)
    const val LOT = 150
    val FUT = Instrument("HAL", InstrumentType.FUTURE, EXPIRY, lotSize = LOT)
    fun put(strike: String) = Instrument("HAL", InstrumentType.PUT, EXPIRY, Paise.of(strike), LOT)
    fun call(strike: String) = Instrument("HAL", InstrumentType.CALL, EXPIRY, Paise.of(strike), LOT)
    fun p(s: String) = Paise.of(s)
    val D1: LocalDate = LocalDate.of(2026, 12, 1)
}
