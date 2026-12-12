package `in`.smkt.vimana.core.charges

import `in`.smkt.vimana.core.money.Paise
import java.math.BigInteger

/** One charge line with the formula behind it, so the owner can check the number. */
data class ChargeLine(val name: String, val amount: Paise, val formula: String)

/** Charges for one round trip (one buy order and one sell order). */
data class ChargeBreakdown(val lines: List<ChargeLine>) {
    val total: Paise get() = lines.fold(Paise.ZERO) { a, l -> a + l.amount }
    fun line(name: String): Paise = lines.firstOrNull { it.name == name }?.amount ?: Paise.ZERO
}

/**
 * NSE F&O round-trip charges from a dated [FeeRates] row:
 * - Brokerage: per executed order, two orders.
 * - STT: on sell-side turnover.
 * - Exchange transaction, SEBI and IPFT: on total turnover (buy + sell).
 * - Stamp duty: on buy-side turnover.
 * - GST: on brokerage + exchange + SEBI + IPFT.
 * Turnover is price × quantity (premium × quantity for options). Each line is rounded to the nearest paisa.
 * Not included: STT on options that expire in the money and are exercised (the tracker closes trades at
 * the last traded price instead).
 */
object FnoCharges {
    private const val ORDERS = 2

    fun roundTrip(rates: FeeRates, buyPrice: Paise, sellPrice: Paise, quantity: Int): ChargeBreakdown {
        require(quantity > 0) { "Quantity must be positive" }
        require(buyPrice.value >= 0 && sellPrice.value >= 0) { "Prices cannot be negative" }
        val buyTo = buyPrice.value * quantity
        val sellTo = sellPrice.value * quantity
        val total = buyTo + sellTo
        val brokerage = Paise(rates.brokeragePerOrderPaise * ORDERS)
        val stt = Paise(ppb(sellTo, rates.sttSellPpb))
        val exchange = Paise(ppb(total, rates.exchangePpb))
        val sebi = Paise(ppb(total, rates.sebiPpb))
        val ipft = Paise(ppb(total, rates.ipftPpb))
        val stamp = Paise(ppb(buyTo, rates.stampBuyPpb))
        val gstBase = brokerage + exchange + sebi + ipft
        val gst = Paise(ppb(gstBase.value, rates.gstPpb))
        fun pct(p: Long) = "${java.math.BigDecimal(p).movePointLeft(PCT_SHIFT).stripTrailingZeros().toPlainString()}%"
        fun rs(p: Long) = Paise(p).toString()
        return ChargeBreakdown(listOf(
            ChargeLine("Brokerage", brokerage, "$ORDERS orders × ${rs(rates.brokeragePerOrderPaise)}"),
            ChargeLine("STT", stt, "${pct(rates.sttSellPpb)} × sell turnover ${rs(sellTo)}"),
            ChargeLine("Exchange", exchange, "${pct(rates.exchangePpb)} × turnover ${rs(total)}"),
            ChargeLine("SEBI", sebi, "${pct(rates.sebiPpb)} × turnover ${rs(total)}"),
            ChargeLine("IPFT", ipft, "${pct(rates.ipftPpb)} × turnover ${rs(total)}"),
            ChargeLine("Stamp duty", stamp, "${pct(rates.stampBuyPpb)} × buy turnover ${rs(buyTo)}"),
            ChargeLine("GST", gst, "${pct(rates.gstPpb)} × (brokerage + exchange + SEBI + IPFT) ${rs(gstBase.value)}"),
        ))
    }

    /** amount × rate / 1e9, rounded half up, exact for any size. */
    private fun ppb(amount: Long, rate: Long): Long {
        val n = BigInteger.valueOf(amount).multiply(BigInteger.valueOf(rate))
        val (q, r) = n.divideAndRemainder(BigInteger.valueOf(FeeRates.PPB)).let { it[0] to it[1] }
        return q.toLong() + if (r.shiftLeft(1) >= BigInteger.valueOf(FeeRates.PPB)) 1 else 0
    }

    /** ppb → percent: 1% = 1e7 ppb. */
    private const val PCT_SHIFT = 7
}
