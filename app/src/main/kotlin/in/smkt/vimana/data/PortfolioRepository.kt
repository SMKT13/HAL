package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import java.time.ZoneId

val IST: ZoneId = ZoneId.of("Asia/Kolkata")

/**
 * Single source of portfolio numbers: every screen observes [summary], which is produced by the
 * core accounting engine from stored transactions and cached quotes.
 */
class PortfolioRepository(private val db: VimanaDatabase, settings: SettingsRepository) {

    val summary: Flow<PortfolioSummary> = combine(
        db.transactions().observeActive(),
        db.adjustments().observeActive(),
        db.market().observeQuotes(),
        settings.settings,
    ) { txns, adjs, quotes, s ->
        PortfolioSummary.compute(
            transactions = txns.map { it.toCore() },
            adjustments = adjs.map { it.toCore() },
            method = s.costMethod,
            prices = quotes.associate { it.instrumentKey to Paise(it.lastPaise) },
            previousCloses = quotes.mapNotNull { q -> q.previousClosePaise?.let { q.instrumentKey to Paise(it) } }.toMap(),
            today = LocalDate.now(IST),
        )
    }.flowOn(Dispatchers.Default)
}
