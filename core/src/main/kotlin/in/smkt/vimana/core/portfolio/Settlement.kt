package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.market.InstrumentType

/** NSE stock futures and options left open at expiry settle in shares, not cash. */
object Settlement {
    /** What holding [p] to expiry means for its owner. */
    fun note(p: Position): String = when {
        p.instrument.type == InstrumentType.FUTURE && p.isLong ->
            "If you hold it to expiry it settles in shares: you must pay the full contract value."
        p.instrument.type == InstrumentType.FUTURE ->
            "If you hold it to expiry it settles in shares: you must deliver the full quantity."
        p.isLong -> "If it ends in the money it settles in shares, and brokers ask for extra margin in the last days."
        else -> "If it ends in the money it settles in shares at the strike price."
    }
}
