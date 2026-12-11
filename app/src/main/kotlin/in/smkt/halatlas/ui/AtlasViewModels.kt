package `in`.smkt.halatlas.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import `in`.smkt.halatlas.AppContainer
import `in`.smkt.halatlas.core.accounting.CostMethod
import `in`.smkt.halatlas.core.accounting.PortfolioSummary
import `in`.smkt.halatlas.data.db.QuoteEntity
import `in`.smkt.halatlas.data.settings.AppSettings
import `in`.smkt.halatlas.data.settings.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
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

class AnalysisViewModel(c: AppContainer) : ViewModel() {
    val quotes: StateFlow<Loadable<Map<String, QuoteEntity>>> = c.database.market().observeQuotes()
        .map<List<QuoteEntity>, Loadable<Map<String, QuoteEntity>>> { l -> Loadable.Ready(l.associateBy { it.instrumentKey }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)
}

fun atlasViewModelFactory(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
    initializer { SettingsViewModel(c) }
    initializer { PortfolioViewModel(c) }
    initializer { AnalysisViewModel(c) }
}
