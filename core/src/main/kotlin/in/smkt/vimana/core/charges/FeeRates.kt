package `in`.smkt.vimana.core.charges

import java.time.LocalDate

/** F&O segment a rate row applies to. */
enum class FeeSegment { FUT, OPT }

/**
 * One dated set of NSE F&O charge rates. Rates are parts per billion (ppb) of turnover:
 * 1% = 10,000,000 ppb. Futures turnover is price × quantity; options turnover is premium × quantity.
 */
data class FeeRates(
    val segment: FeeSegment,
    val effectiveFrom: LocalDate,
    val brokeragePerOrderPaise: Long,
    val sttSellPpb: Long,
    val exchangePpb: Long,
    val sebiPpb: Long,
    val stampBuyPpb: Long,
    val ipftPpb: Long,
    val gstPpb: Long,
    val sourceNote: String,
) {
    init {
        require(brokeragePerOrderPaise >= 0) { "Brokerage cannot be negative" }
        listOf(sttSellPpb, exchangePpb, sebiPpb, stampBuyPpb, ipftPpb, gstPpb).forEach { require(it in 0..PPB) { "Rate out of range: $it" } }
    }

    companion object {
        const val PPB = 1_000_000_000L

        /** Upstox flat F&O brokerage, ₹20 per executed order (owner can change it). */
        const val DEFAULT_BROKERAGE_PAISE = 2_000L

        private val STT_HIKE: LocalDate = LocalDate.of(2026, 4, 1)
        private val EARLIEST: LocalDate = LocalDate.of(2024, 10, 1)
        private const val SOURCE_NOW =
            "NSE rates as listed on zerodha.com/charges (Dec 2026); STT from 1 Apr 2026 (Finance Act 2026)."
        private const val SOURCE_BEFORE =
            "STT before 1 Apr 2026 (0.02% futures, 0.1% options). Exchange, SEBI, stamp and IPFT rates assumed the same as now."

        private fun rows(segment: FeeSegment, from: LocalDate, stt: Long, exchange: Long, stamp: Long, note: String) =
            FeeRates(segment, from, DEFAULT_BROKERAGE_PAISE, sttSellPpb = stt, exchangePpb = exchange, sebiPpb = 1_000,
                stampBuyPpb = stamp, ipftPpb = 1, gstPpb = 180_000_000, sourceNote = note)

        /** Built-in schedule used to seed the database. */
        val DEFAULTS: List<FeeRates> = listOf(
            rows(FeeSegment.FUT, EARLIEST, stt = 200_000, exchange = 18_300, stamp = 20_000, note = SOURCE_BEFORE),
            rows(FeeSegment.OPT, EARLIEST, stt = 1_000_000, exchange = 355_300, stamp = 30_000, note = SOURCE_BEFORE),
            rows(FeeSegment.FUT, STT_HIKE, stt = 500_000, exchange = 18_300, stamp = 20_000, note = SOURCE_NOW),
            rows(FeeSegment.OPT, STT_HIKE, stt = 1_500_000, exchange = 355_300, stamp = 30_000, note = SOURCE_NOW),
        )

        /** The row in force on [day] for [segment], or null if [day] is before every row. */
        fun inForce(schedule: List<FeeRates>, segment: FeeSegment, day: LocalDate): FeeRates? =
            schedule.filter { it.segment == segment && !it.effectiveFrom.isAfter(day) }.maxByOrNull { it.effectiveFrom }
    }
}
