package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/**
 * Raw user input for one transaction (from the entry form or a CSV row). [validate] is the single
 * place input rules live, so manual entry and import behave identically.
 */
data class TransactionDraft(
    val date: String,
    val type: String,
    val underlying: String = "HAL",
    val expiry: String = "",
    val strike: String = "",
    val side: String,
    val quantity: String,
    val price: String,
    val charges: String = "0",
    val lotSize: String = "",
    val notes: String = "",
) {
    sealed interface Result {
        data class Ok(val transaction: Transaction) : Result
        data class Invalid(val errors: List<String>) : Result
    }

    /** [today] is the date in India: a trade that has not happened yet is refused, since it would count in P&L at once. */
    fun validate(id: Long = 0, today: LocalDate = LocalDate.now(IST)): Result {
        val errors = mutableListOf<String>()
        val d = parseDate(date).also { if (it == null) errors += "Date must be YYYY-MM-DD or DD-MM-YYYY" }
        if (d != null && d.isAfter(today)) errors += FUTURE_DATE
        val t = when (type.trim().uppercase()) {
            "FUT", "FUTURE", "FUTURES" -> InstrumentType.FUTURE
            "CE", "CALL" -> InstrumentType.CALL
            "PE", "PUT" -> InstrumentType.PUT
            "EQ", "EQUITY", "STOCK", "CASH" -> InstrumentType.EQUITY
            else -> { errors += "Instrument type must be FUT, CE, PE or EQ"; null }
        }
        val s = when (side.trim().uppercase()) {
            "BUY", "B" -> Side.BUY
            "SELL", "S" -> Side.SELL
            else -> { errors += "Side must be BUY or SELL"; null }
        }
        val q = quantity.trim().replace(",", "").toIntOrNull()?.takeIf { it > 0 }.also { if (it == null) errors += "Quantity must be a whole number above 0" }
        val p = money(price)?.takeIf { it.value >= 0 }.also { if (it == null) errors += "Price must be a number with at most 2 decimals" }
        val c = (if (charges.isBlank()) Paise.ZERO else money(charges))?.takeIf { it.value >= 0 }.also { if (it == null) errors += "Charges must be 0 or more" }
        val lot = if (lotSize.isBlank()) 1 else lotSize.trim().toIntOrNull()?.takeIf { it > 0 }.also { if (it == null) errors += "Lot size must be a whole number above 0" }
        if (underlying.isBlank()) errors += "Underlying is required"

        var exp: LocalDate? = null
        var strikeP: Paise? = null
        if (t != null && t != InstrumentType.EQUITY) {
            exp = parseDate(expiry).also { if (it == null) errors += "Expiry is required for futures and options" }
        }
        if (t == InstrumentType.CALL || t == InstrumentType.PUT) {
            strikeP = money(strike)?.takeIf { it.value > 0 }.also { if (it == null) errors += "Strike is required for options" }
        }
        if (q != null && lot != null && t != InstrumentType.EQUITY && q % lot != 0) errors += "Quantity $q is not a whole number of lots of $lot"
        if (d != null && exp != null && d.isAfter(exp)) errors += "Trade date is after expiry"
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        return Result.Ok(
            Transaction(
                id = id,
                instrument = Instrument(underlying.trim().uppercase(), t!!, exp, strikeP, lot!!),
                side = s!!, quantity = q!!, price = p!!, date = d!!, charges = c!!, notes = notes.trim(),
            )
        )
    }

    companion object {
        const val FUTURE_DATE = "Date is in the future. Check the year and month"
        private val IST = ZoneId.of("Asia/Kolkata")

        // Strict, like ISO: a day that doesn't exist (31-04-2026) is refused, never moved to the month's last day.
        private val formats = listOf(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT),
        )

        /** The typed date when it is valid and not after [today]; null otherwise. */
        fun pastDate(s: String, today: LocalDate = LocalDate.now(IST)): LocalDate? = parseDate(s)?.takeIf { !it.isAfter(today) }

        fun isFuture(s: String, today: LocalDate = LocalDate.now(IST)): Boolean = parseDate(s)?.isAfter(today) == true

        fun parseDate(s: String): LocalDate? {
            val t = s.trim()
            if (t.isEmpty()) return null
            for (f in formats) try { return LocalDate.parse(t, f) } catch (_: DateTimeParseException) {}
            return null
        }

        private fun money(s: String): Paise? = try { Paise.of(s) } catch (_: Exception) { null }
    }
}
