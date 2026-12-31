package `in`.smkt.vimana.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.fundamentals.Financials
import `in`.smkt.vimana.core.fundamentals.FundamentalValue
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.instrumentKey
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.portfolio.trendSignal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PlanViewModel(private val c: AppContainer) : ViewModel() {
    /** HAL lot size from the latest Upstox option chain; null until one is stored. NSE revises lot sizes. */
    val lotSize: StateFlow<Int?> = c.database.market().observeLotSize(MarketKeys.UNDERLYING)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val report: StateFlow<Loadable<PlanningReport>> = c.planning.report
        .map<PlanningReport, Loadable<PlanningReport>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)
    /** Null until read, so Today never flashes the blocked alerts notice at someone who switched alerts off. */
    val phoneAlerts: StateFlow<Boolean?> = c.settings.settings.map { it.phoneAlerts }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** The open book, for the position card. Null until read. */
    val portfolio: StateFlow<PortfolioState?> = c.portfolio.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /** HAL's stored daily prices, split-adjusted, for the range on Ahead; null with under about a year of them. */
    val history: StateFlow<PriceHistory?> = c.database.market().observeCandles(MarketKeys.SPOT, "1d")
        .map { rows -> PriceHistory.of(rows.map { it.toCore() }, IST) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Typical HAL moves from the same prices, for the recovery pace check. */
    val moves: StateFlow<MoveRanges?> = history.map { it?.let(MoveRanges::of) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The newest quarter whose results are stored, so results that are already out are not shown as due. */
    val latestResults: StateFlow<YearMonth?> = c.database.derivatives().observeFundamentals()
        .map { rows -> Financials.latestQuarter(rows.map { FundamentalValue(it.metric, it.period, it.value) }) }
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
    /**
     * Closes count from the last session, so a day that has just ended is checked at once. Saving the same prices again keeps the
     * days already counted; after a new entry they count from that entry.
     */
    fun setClosingLevels(exitBelow: Paise?, stepUpAbove: Paise?, exitAfterStepUp: Paise?) = viewModelScope.launch {
        val s = c.settings.settings.first()
        val new = ClosingLevels(exitBelow, stepUpAbove, exitAfterStepUp, MarketCalendar.sessionOf(ZonedDateTime.now(IST), s.holidays))
        val old = s.closingLevels
        val same = old != null && old.copy(setOn = new.setOn) == new
        val held = (report.value as? Loadable.Ready)?.value?.closing?.heldSince
        c.settings.setClosingLevels(when {
            exitBelow == null -> null
            same -> old.copy(setOn = maxOf(old.setOn, held ?: old.setOn))
            else -> new
        })
    }
    fun setMyRules(text: String?) = viewModelScope.launch { c.settings.setMyRules(text) }
    fun setRecoveryTarget(date: LocalDate?) = viewModelScope.launch { c.settings.setRecoveryTarget(date?.toEpochDay()) }
}
