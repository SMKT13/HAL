package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.analysis.splitAdjustedBars
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingRules
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import java.time.LocalDate

/** HAL's stored closes against the owner's exit price, for the long futures or shares held now. A day is stored only once its close is known. */
internal fun closingStatus(levels: ClosingLevels?, daily: List<CandleEntity>, trades: List<TransactionEntity>, today: LocalDate): ClosingStatus? {
    if (levels == null) return null
    val since = ClosingRules.heldLongSince(trades.filter { !it.voided && it.source != SAMPLE }.map { it.toCore() }, today)
    return ClosingRules.status(levels, splitAdjustedBars(daily.map { it.toCore() }, IST), since)
}

/** The same, read from the database, for the background alert check. */
internal suspend fun closingStatus(db: VimanaDatabase, levels: ClosingLevels?, today: LocalDate): ClosingStatus? =
    if (levels == null) null else closingStatus(levels, db.market().candles(MarketKeys.SPOT, "1d"), db.transactions().all(), today)
