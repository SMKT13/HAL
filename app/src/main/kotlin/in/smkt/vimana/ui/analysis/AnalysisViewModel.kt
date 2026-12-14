package `in`.smkt.vimana.ui.analysis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.ui.Loadable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AnalysisViewModel(private val c: AppContainer) : ViewModel() {
    val range = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.core.analysis.ChartRange.M3)
    val style = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.ui.analysis.ChartStyle.LINE)

    val refreshing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val live = c.live.status
    val marketStatus = c.live.marketStatus
    val connected = c.settings.settings.map { it.upstoxConnected }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** Today's P&L from the accounting engine when positions exist; null when unknown or nothing is held. */
    val todayPnl: StateFlow<`in`.smkt.vimana.core.money.Paise?> = c.portfolio.state
        .map { p -> p.summary.todayPnl.takeIf { p.summary.valuations.isNotEmpty() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun refresh() = viewModelScope.launch {
        if (refreshing.value) return@launch
        refreshing.value = true
        try { c.refreshNow(includeSlow = true) } finally { refreshing.value = false }
    }

    private val db = c.database

    val peers: StateFlow<`in`.smkt.vimana.data.PeersView> = `in`.smkt.vimana.data.PeersData.flow(c.database)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), `in`.smkt.vimana.data.PeersView(emptyList(), null))

    /** Expiry chip picked on the F&O card; null = nearest. */
    val expiry = kotlinx.coroutines.flow.MutableStateFlow<java.time.LocalDate?>(null)

    /** Saves a trade prefilled from the chain or a futures card. Returns validation errors, empty when saved. */
    fun addTrade(draft: `in`.smkt.vimana.core.portfolio.TransactionDraft): List<String> =
        when (val r = draft.validate()) {
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Invalid -> r.errors
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok -> {
                viewModelScope.launch { c.portfolio.add(r.transaction) }
                emptyList()
            }
        }

    val state: StateFlow<Loadable<`in`.smkt.vimana.ui.analysis.AnalysisState>> =
        `in`.smkt.vimana.ui.analysis.analysisStateFlow(db, range, expiry)
            .map<`in`.smkt.vimana.ui.analysis.AnalysisState, Loadable<`in`.smkt.vimana.ui.analysis.AnalysisState>> { Loadable.Ready(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)

    fun setSaved(id: String, saved: Boolean) = viewModelScope.launch { db.announcements().setSaved(id, saved) }
}
