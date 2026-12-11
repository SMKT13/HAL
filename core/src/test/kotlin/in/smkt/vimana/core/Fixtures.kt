package `in`.smkt.vimana.core

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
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
