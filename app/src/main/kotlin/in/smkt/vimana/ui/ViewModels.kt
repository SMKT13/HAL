package `in`.smkt.vimana.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.data.settings.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.db.toChain
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
}

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    fun setTheme(t: ThemeMode) = viewModelScope.launch { c.settings.setTheme(t) }
    fun setCostMethod(m: CostMethod) = viewModelScope.launch { c.settings.setCostMethod(m) }
    fun setExternalAi(v: Boolean) = viewModelScope.launch { c.settings.setExternalAiEnabled(v) }
    fun setPortfolioConsent(v: Boolean) = viewModelScope.launch { c.settings.setAiPortfolioConsent(v) }
    fun setKeepHistory(v: Boolean) = viewModelScope.launch { c.settings.setKeepChatHistory(v) }
}

class PortfolioViewModel(c: AppContainer) : ViewModel() {
    val summary: StateFlow<Loadable<PortfolioSummary>> = c.portfolio.summary
        .map<PortfolioSummary, Loadable<PortfolioSummary>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AnalysisViewModel(private val c: AppContainer) : ViewModel() {
    val range = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.core.analysis.ChartRange.M3)
    val style = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.ui.analysis.ChartStyle.CANDLE)

    private val db = c.database
    private val today = java.time.LocalDate.now(`in`.smkt.vimana.data.IST).toEpochDay()

    private val chartFlow = range.flatMapLatest { r ->
        db.market().observeCandles(`in`.smkt.vimana.core.market.MarketKeys.SPOT, r.interval).map { rows ->
            val core = rows.map { it.toCore() }
            `in`.smkt.vimana.core.analysis.ChartModel.of(core, r) to rows.lastOrNull()
        }
    }

    private val dailyFlow = db.market().observeCandles(`in`.smkt.vimana.core.market.MarketKeys.SPOT, "1d").map { rows ->
        `in`.smkt.vimana.core.analysis.TechnicalSnapshot.of(rows.map { it.toCore() })
    }

    private val marketFlow = combine(db.market().observeQuotes(), db.derivatives().observeLatestChain("HAL", today)) { q, chain -> q to chain }

    private val infoFlow = combine(db.derivatives().observeFundamentals(), db.announcements().observeTop(3)) { f, n -> f to n }

    val state: StateFlow<Loadable<`in`.smkt.vimana.ui.analysis.AnalysisState>> =
        combine(chartFlow, dailyFlow, marketFlow, infoFlow, range) { chart, snap, market, info, r ->
            val quotes = market.first.associateBy { it.instrumentKey }
            val chain = market.second.toChain()
            val spot = quotes[`in`.smkt.vimana.core.market.MarketKeys.SPOT]
            val fut = quotes.values.filter { `in`.smkt.vimana.core.market.MarketKeys.isHalFuture(it.instrumentKey) }.minByOrNull { it.instrumentKey }
            val deriv = chain?.let {
                `in`.smkt.vimana.core.analysis.DerivativesSummary.of(
                    it,
                    spot?.let { q -> `in`.smkt.vimana.core.money.Paise(q.lastPaise) },
                    fut?.let { q -> `in`.smkt.vimana.core.money.Paise(q.lastPaise) },
                    fut?.previousClosePaise?.let { v -> `in`.smkt.vimana.core.money.Paise(v) },
                    fut?.openInterest, fut?.previousOpenInterest,
                )
            }
            Loadable.Ready(
                `in`.smkt.vimana.ui.analysis.AnalysisState(
                    quotes = quotes, range = r, chart = chart.first, chartSource = chart.second,
                    snapshot = snap, assessment = snap?.let { `in`.smkt.vimana.core.analysis.DailyAssessment.of(it, deriv) },
                    derivatives = deriv, chain = chain, fundamentals = info.first, news = info.second,
                )
            )
        }.flowOn(kotlinx.coroutines.Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)

    fun setSaved(id: String, saved: Boolean) = viewModelScope.launch { db.announcements().setSaved(id, saved) }
}

fun vimanaViewModelFactory(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
    initializer { SettingsViewModel(c) }
    initializer { PortfolioViewModel(c) }
    initializer { AnalysisViewModel(c) }
}
