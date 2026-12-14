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

class PlanViewModel(private val c: AppContainer) : ViewModel() {
    /** HAL lot size from the latest Upstox option chain; null until one is stored. NSE revises lot sizes. */
    val lotSize: StateFlow<Int?> = c.database.market().observeLotSize(`in`.smkt.vimana.core.market.MarketKeys.UNDERLYING)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val report: StateFlow<Loadable<`in`.smkt.vimana.core.planning.PlanningReport>> = c.planning.report
        .map<`in`.smkt.vimana.core.planning.PlanningReport, Loadable<`in`.smkt.vimana.core.planning.PlanningReport>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    fun setMonthlyLossCap(paise: Long?) = viewModelScope.launch { c.settings.setMonthlyLossCap(paise) }
    fun setRecoveryTarget(date: java.time.LocalDate?) = viewModelScope.launch { c.settings.setRecoveryTarget(date?.toEpochDay()) }

    /** Puts a question in Ask's input box. Nothing is sent until the owner presses Send there. */
    fun prefillAsk(question: String) { c.askPrefill.value = question }
}
