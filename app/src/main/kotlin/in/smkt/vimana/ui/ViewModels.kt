package `in`.smkt.vimana.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.core.accounting.CostMethod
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

    val busy = kotlinx.coroutines.flow.MutableStateFlow(false)
    val upstoxMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun connectUpstox(token: String) = viewModelScope.launch {
        busy.value = true
        upstoxMessage.value = "Checking token…"
        val err = c.connectUpstox(token)
        if (err != null) { upstoxMessage.value = err; busy.value = false; return@launch }
        upstoxMessage.value = "Connected. Downloading market data…"
        val r = c.refreshNow(includeSlow = true)
        upstoxMessage.value = if (r.errors.isEmpty()) "Connected. Market data updated." else "Connected, with ${r.errors.size} issue(s); see status below."
        busy.value = false
    }

    fun refresh() = viewModelScope.launch {
        if (busy.value) return@launch
        busy.value = true
        upstoxMessage.value = "Refreshing…"
        val r = c.refreshNow(includeSlow = true)
        upstoxMessage.value = if (r.errors.isEmpty()) "Market data updated." else "Updated with ${r.errors.size} issue(s)."
        busy.value = false
    }

    fun disconnectUpstox() = viewModelScope.launch {
        c.disconnectUpstox()
        upstoxMessage.value = "Token removed from this device."
    }
}

class PortfolioViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<Loadable<`in`.smkt.vimana.data.PortfolioState>> = c.portfolio.state
        .map<`in`.smkt.vimana.data.PortfolioState, Loadable<`in`.smkt.vimana.data.PortfolioState>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)

    val plans: StateFlow<`in`.smkt.vimana.data.PlansState?> = c.plans.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Validates and creates a plan with its entry. Returns errors, empty on success. */
    fun createPlan(f: `in`.smkt.vimana.ui.portfolio.PlanForm): List<String> {
        val r = f.toPlan()
        if (r.second.isNotEmpty()) return r.second
        val (plan, inst, qty, charges) = r.first!!
        viewModelScope.launch { c.plans.create(plan, inst, f.date(), qty, charges, f.notes.trim()); messages.send("Plan and entry saved") }
        return emptyList()
    }

    fun recordExit(v: `in`.smkt.vimana.data.PlanView, date: java.time.LocalDate, price: `in`.smkt.vimana.core.money.Paise, qty: Int, charges: `in`.smkt.vimana.core.money.Paise) =
        viewModelScope.launch { c.plans.recordExit(v, date, price, qty, charges); messages.send("Exit recorded") }

    fun addNote(planId: Long, text: String) = viewModelScope.launch { c.plans.addNote(planId, text) }

    /** One-off messages for a snackbar. */
    val messages = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.BUFFERED)

    fun add(draft: `in`.smkt.vimana.core.portfolio.TransactionDraft): List<String> =
        when (val r = draft.validate()) {
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Invalid -> r.errors
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok -> {
                viewModelScope.launch { c.portfolio.add(r.transaction); messages.send("Transaction saved") }
                emptyList()
            }
        }

    fun void(id: Long, reason: String) = viewModelScope.launch {
        messages.send(if (c.portfolio.void(id, reason)) "Transaction voided" else "Already voided")
    }

    fun import(text: String) = viewModelScope.launch {
        val o = c.portfolio.import(text)
        messages.send(buildString {
            append("Imported ${o.added}")
            if (o.duplicates > 0) append(", skipped ${o.duplicates} already imported")
            if (o.errors.isNotEmpty()) append(", ${o.errors.size} row(s) rejected (line ${o.errors.take(3).joinToString { it.line.toString() }}: ${o.errors.first().messages.first()})")
        })
    }

    fun settle(p: `in`.smkt.vimana.core.accounting.Position, underlying: `in`.smkt.vimana.core.money.Paise) = viewModelScope.launch {
        c.portfolio.settleExpiry(p, underlying); messages.send("Expiry settlement recorded")
    }

    fun addAdjustment(date: java.time.LocalDate, amount: `in`.smkt.vimana.core.money.Paise, note: String) = viewModelScope.launch {
        c.portfolio.addAdjustment(date, amount, note); messages.send("Historical P&L recorded")
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AnalysisViewModel(private val c: AppContainer) : ViewModel() {
    val range = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.core.analysis.ChartRange.M3)
    val style = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.ui.analysis.ChartStyle.CANDLE)

    val refreshing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val connected = c.settings.settings.map { it.upstoxConnected }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun refresh() = viewModelScope.launch {
        if (refreshing.value) return@launch
        refreshing.value = true
        try { c.refreshNow(includeSlow = true) } finally { refreshing.value = false }
    }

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
