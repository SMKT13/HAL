package `in`.smkt.vimana.ui.analysis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.saveOutcome
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.PeersData
import `in`.smkt.vimana.data.PeersView
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow

/** Your P&L and the day it is for: "today" or "on 24 Dec". */
data class MyPnl(val amount: Paise, val day: String)

@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisViewModel(private val c: AppContainer) : ViewModel() {
    val range = MutableStateFlow(ChartRange.M3)
    val style = MutableStateFlow(ChartStyle.LINE)

    val refreshing = MutableStateFlow(false)
    val live = c.live.status
    val marketStatus = c.live.marketStatus
    val connected = c.settings.settings.map { it.upstoxConnected }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** The latest session's P&L from the accounting engine when positions exist; null when unknown or nothing is held. */
    val todayPnl: StateFlow<MyPnl?> = c.portfolio.state
        .map { p ->
            p.summary.todayPnl.takeIf { p.summary.valuations.isNotEmpty() }
                ?.let { MyPnl(it, MarketCalendar.dayWord(p.pnlDay ?: p.today, p.today)) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** NSE holidays for the market status when the live feed gives none; null until loaded. */
    val holidays: StateFlow<Map<LocalDate, String>?> = c.settings.settings.map { it.holidays }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refresh() = viewModelScope.launch {
        if (refreshing.value) return@launch
        refreshing.value = true
        try { c.refreshNow(includeSlow = true) } finally { refreshing.value = false }
    }

    private val db = c.database

    val peers: StateFlow<PeersView> = PeersData.flow(c.database)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PeersView(emptyList(), null))

    /** Expiry chip picked on the F&O card; null = nearest. */
    val expiry = MutableStateFlow<LocalDate?>(null)

    /** One-off messages for a snackbar. */
    val messages = Channel<String>(Channel.BUFFERED)

    /** Saves a trade prefilled from the chain or a futures card. Returns validation errors; empty when the save was started. */
    fun addTrade(draft: TransactionDraft): List<String> =
        when (val r = draft.validate()) {
            is TransactionDraft.Result.Invalid -> r.errors
            is TransactionDraft.Result.Ok -> {
                viewModelScope.launch {
                    messages.send(saveOutcome("Trade saved in Portfolio") { c.portfolio.add(r.transaction) })
                }
                emptyList()
            }
        }

    val state: StateFlow<Loadable<AnalysisState>> =
        analysisStateFlow(db, range, expiry, newsLabels = c.news.labels)
            .map<AnalysisState, Loadable<AnalysisState>> { Loadable.Ready(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)

    fun setSaved(id: String, saved: Boolean) = viewModelScope.launch { db.announcements().setSaved(id, saved) }
}
