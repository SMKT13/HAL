package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate

enum class Side { BUY, SELL }

enum class TxnKind {
    /** A normal buy or sell. */
    TRADE,
    /** Closing entry generated at expiry at the settlement value (intrinsic value for options). */
    EXPIRY_SETTLEMENT,
}

/**
 * An immutable transaction record. Transactions are never edited in place: corrections are
 * recorded as new transactions (or by voiding with an audit entry in the data layer).
 *
 * [quantity] is in units (shares), always positive; [price] is per unit; [charges] covers
 * brokerage, STT, exchange fees, GST and stamp duty for this fill.
 */
data class Transaction(
    val id: Long,
    val instrument: Instrument,
    val side: Side,
    val quantity: Int,
    val price: Paise,
    val date: LocalDate,
    val charges: Paise = Paise.ZERO,
    val kind: TxnKind = TxnKind.TRADE,
    val notes: String = "",
    val tradePlanId: Long? = null,
    /**
     * Replay order within a day. Normally the id; a corrected trade keeps the sequence of the
     * trade it replaces, so a correction never moves it after later trades of the same day.
     */
    val sequence: Long = id,
) {
    init {
        require(quantity > 0) { "Quantity must be positive (txn $id)" }
        require(price.value >= 0) { "Price cannot be negative (txn $id)" }
        require(charges.value >= 0) { "Charges cannot be negative (txn $id)" }
    }

    val signedQty: Int get() = if (side == Side.BUY) quantity else -quantity
    val value: Paise get() = price * quantity
}

/**
 * Lifetime realised P&L from history that was not entered trade-by-trade
 * (for example the result of an older broker account). Kept separate and visible for audit.
 */
data class RealisedAdjustment(val id: Long, val date: LocalDate, val amount: Paise, val note: String)

enum class CostMethod { FIFO, WEIGHTED_AVERAGE }
