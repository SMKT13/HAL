package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.InstrumentType
import java.time.LocalDate
import java.time.ZoneId

/**
 * A rollover: close the whole open position in its current expiry and open the same quantity, same
 * direction, same strike and type in a later expiry, on the same day. Both trades are validated
 * together so neither is saved alone.
 */
object Rollover {
    sealed interface Result {
        data class Ok(val close: Transaction, val open: Transaction) : Result
        data class Invalid(val errors: List<String>) : Result
    }

    @Suppress("LongParameterList")
    fun plan(
        p: Position, date: String, nextExpiry: LocalDate?, closePrice: String, openPrice: String,
        closeCharges: String = "0", openCharges: String = "0",
        /** Lot size of the later expiry when known (NSE revises lot sizes); null keeps the current one. */
        nextLotSize: Int? = null,
        today: LocalDate = LocalDate.now(ZoneId.of("Asia/Kolkata")),
    ): Result {
        val i = p.instrument
        val errors = check(p, nextExpiry)
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        val qty = kotlin.math.abs(p.netQty).toString()
        val type = mapOf(InstrumentType.FUTURE to "FUT", InstrumentType.CALL to "CE").getOrDefault(i.type, "PE")
        val strike = i.strike?.let { it.rupees.toBigDecimal().stripTrailingZeros().toPlainString() }.orEmpty()
        val closeSide = if (p.isLong) "SELL" else "BUY"
        val openSide = if (p.isLong) "BUY" else "SELL"
        val base = TransactionDraft(date = date, type = type, underlying = i.underlying, expiry = i.expiry.toString(), strike = strike,
            side = closeSide, quantity = qty, price = closePrice, charges = closeCharges, lotSize = i.lotSize.toString(), notes = "Rollover: close")
        val close = base.validate(today = today)
        val open = base.copy(expiry = nextExpiry.toString(), side = openSide, price = openPrice, charges = openCharges, notes = "Rollover: open",
            lotSize = (nextLotSize ?: i.lotSize).toString()).validate(today = today)
        val errs = listOf(close, open).filterIsInstance<TransactionDraft.Result.Invalid>().flatMap { it.errors }.distinct()
        return if (errs.isNotEmpty()) Result.Invalid(errs)
            else Result.Ok((close as TransactionDraft.Result.Ok).transaction, (open as TransactionDraft.Result.Ok).transaction)
    }

    private fun check(p: Position, nextExpiry: LocalDate?): List<String> {
        val i = p.instrument
        val errors = mutableListOf<String>()
        if (p.netQty == 0) errors += "Nothing open to roll"
        if (i.type == InstrumentType.EQUITY || i.expiry == null) errors += "Only futures and options can be rolled"
        if (nextExpiry == null) errors += "Pick the expiry to roll into"
        else if (i.expiry != null && !nextExpiry.isAfter(i.expiry)) errors += "The new expiry must be after ${i.expiry}"
        return errors
    }
}
