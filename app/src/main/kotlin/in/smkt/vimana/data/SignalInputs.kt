package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.analysis.DerivativesSummary
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.BriefingInputs
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.OptionChainRowEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.toChain
import `in`.smkt.vimana.data.db.toCore
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.map

/** Briefing inputs from stored data only. Sample trades are not counted as open positions. */
internal fun buildInputs(
    quotes: List<QuoteEntity>,
    spotDaily: List<CandleEntity>,
    chainRows: List<OptionChainRowEntity>,
    txns: List<TransactionEntity>,
): BriefingInputs {
    val q = quotes.associateBy { it.instrumentKey }
    fun change(k: String) = q[k]?.let { e -> e.previousClosePaise?.takeIf { it != 0L }?.let { (e.lastPaise - it) * PCT / it } }
    val spot = q[MarketKeys.SPOT]
    val fut = MarketKeys.nearestFuture(quotes, LocalDate.now(IST)) { it.instrumentKey }
    val deriv = chainRows.toChain()?.let {
        DerivativesSummary.of(it, spot?.let { s -> Paise(s.lastPaise) }, fut?.let { f -> Paise(f.lastPaise) },
            fut?.previousClosePaise?.let(::Paise), fut?.openInterest, fut?.previousOpenInterest)
    }
    val peerQuotes = MarketKeys.PEERS.associateWith { change(MarketKeys.peerKey(it)) }
    val peerAsOf = MarketKeys.PEERS.mapNotNull { q[MarketKeys.peerKey(it)]?.asOfMillis }.maxOrNull()?.let(Instant::ofEpochMilli)
    val open = txns.filter { !it.voided && it.source != "SAMPLE" }.groupBy { it.instrumentKey }.mapNotNull { (k, rows) ->
        // Readable names ("HAL 4400 PE 29 DEC +300"), the same names the AI briefing uses for legs.
        rows.sumOf { if (it.side == "BUY") it.quantity else -it.quantity }.takeIf { it != 0 }
            ?.let { "${Instrument.labelOf(k)} ${if (it > 0) "+" else ""}$it" }
    }
    return BriefingInputs.build(
        spotDaily.map { it.toCore() }, spot?.asOfMillis?.let(Instant::ofEpochMilli),
        change(MarketKeys.NIFTY_50), q[MarketKeys.NIFTY_50]?.asOfMillis?.let(Instant::ofEpochMilli),
        peerQuotes, peerAsOf, deriv, open,
    )
}

private const val PCT = 100.0
