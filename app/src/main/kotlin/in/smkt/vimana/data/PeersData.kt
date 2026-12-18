package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.fundamentals.PeerRow
import `in`.smkt.vimana.core.fundamentals.Peers
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.db.FundamentalEntity
import `in`.smkt.vimana.data.db.PeerRatioEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.toCore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalDate

/** The peers table and when its newest value was stored. */
data class PeersView(val rows: List<PeerRow>, val asOfMillis: Long?)

/** Builds the peers table from stored Upstox data only: quotes, daily candles and key ratios. */
object PeersData {
    /**
     * Everything comes from Room flows, so the table updates when any stored value changes. Rebuilt for each IST date in
     * [dates], so the 1Y change keeps measuring from a year before today when the screen stays open for days.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun flow(db: VimanaDatabase, dates: Flow<LocalDate> = istDates()): Flow<PeersView> = dates.flatMapLatest { today ->
        val keys = Peers.SYMBOLS.map(::keyOf)
        val since = today.minusDays(DAILY_DAYS).atStartOfDay(IST).toInstant().toEpochMilli()
        combine(db.market().observeQuotes(), db.peerRatios().observeAll(), db.derivatives().observeFundamentals(),
            db.market().observeDaily(keys, since)) { q, r, f, d -> build(q, r, f, d.groupBy { it.instrumentKey }, today) }
    }

    private fun keyOf(sym: String) = if (sym == MarketKeys.UNDERLYING) MarketKeys.SPOT else MarketKeys.peerKey(sym)

    fun build(
        quotes: List<QuoteEntity>, ratios: List<PeerRatioEntity>, fund: List<FundamentalEntity>, daily: Map<String, List<CandleEntity>>, today: LocalDate,
    ): PeersView {
        val byKey = quotes.associateBy { it.instrumentKey }
        val rows = Peers.SYMBOLS.map { sym ->
            val hal = sym == MarketKeys.UNDERLYING
            val key = keyOf(sym)
            val quote = byKey[key]
            val last = quote?.lastPaise?.takeIf { it > 0 }?.let { it / PAISE }
            val prev = quote?.previousClosePaise?.takeIf { it > 0 }?.let { it / PAISE }
            fun ratio(name: String) = if (hal) fund.firstOrNull { it.metric == name && it.period == "Latest" }?.value
            else ratios.firstOrNull { it.symbol == sym && it.metric == name }?.value
            PeerRow(
                symbol = sym, price = last, dayPct = if (last != null && prev != null) (last - prev) / prev * PCT else null,
                yearPct = Peers.yearChange(daily[key].orEmpty().map { it.toCore() }, last, today),
                marketCapCr = null, pe = ratio("P/E"), roe = ratio("ROE"), isHal = hal,
            )
        }
        val asOf = (quotes.filter { it.instrumentKey in Peers.SYMBOLS.map(::keyOf) }.map { it.asOfMillis } +
            ratios.map { it.asOfMillis }).maxOrNull()
        return PeersView(rows, asOf)
    }

    /** A year and a week, so the close a year ago is included. */
    private const val DAILY_DAYS = 375L
    private const val PAISE = 100.0
    private const val PCT = 100.0
}
