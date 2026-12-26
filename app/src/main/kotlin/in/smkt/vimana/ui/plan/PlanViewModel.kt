package `in`.smkt.vimana.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.Loadable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.ui.portfolio.trendSignal
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.planning.PlanningReport
import java.time.LocalDate
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.QuoteEntity

class PlanViewModel(private val c: AppContainer) : ViewModel() {
    /** HAL lot size from the latest Upstox option chain; null until one is stored. NSE revises lot sizes. */
    val lotSize: StateFlow<Int?> = c.database.market().observeLotSize(MarketKeys.UNDERLYING)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val report: StateFlow<Loadable<PlanningReport>> = c.planning.report
        .map<PlanningReport, Loadable<PlanningReport>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)
    /** Null until read, so Today never flashes the blocked alerts notice at someone who switched alerts off. */
    val phoneAlerts: StateFlow<Boolean?> = c.settings.settings.map { it.phoneAlerts }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /** Typical HAL moves from the stored daily bars, for the recovery pace check; null with under about a year of them. */
    val moves: StateFlow<MoveRanges?> = c.database.market().observeCandles(MarketKeys.SPOT, "1d")
        .map { rows -> PriceHistory.of(rows.map { it.toCore() }, IST)?.let(MoveRanges::of) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The Exit and re-entry signal, shown as one line on Today. Read only. */
    val trend: StateFlow<`in`.smkt.vimana.core.strategy.TrendSignal?> = c.trendSignal()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Latest stored HAL spot quote, for the price row on Today. Read only; Today never refreshes on its own. */
    val spot: StateFlow<QuoteEntity?> = c.database.market().observeQuotes()
        .map { q -> q.firstOrNull { it.instrumentKey == MarketKeys.SPOT } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Latest stored NIFTY 50 quote, the benchmark tile on Today. Read only. */
    val benchmark: StateFlow<QuoteEntity?> = c.database.market().observeQuotes()
        .map { q -> q.firstOrNull { it.instrumentKey == MarketKeys.NIFTY_50 } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Today's paper idea as the Ideas tab last stored it. Read only: opening Today runs no signal check. */
    val idea: StateFlow<TodayIdea?> = c.signals.state
        .map { TodayIdea.from(it, LocalDate.now(IST)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setMonthlyLossCap(paise: Long?) = viewModelScope.launch { c.settings.setMonthlyLossCap(paise) }
    fun setRecoveryTarget(date: LocalDate?) = viewModelScope.launch { c.settings.setRecoveryTarget(date?.toEpochDay()) }

    /** Puts a question in Ask's input box. Nothing is sent until the owner presses Send there. */
    fun prefillAsk(question: String) { c.askPrefill.value = question }
}
