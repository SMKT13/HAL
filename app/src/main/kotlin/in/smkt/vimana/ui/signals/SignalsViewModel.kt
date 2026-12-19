package `in`.smkt.vimana.ui.signals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.Loadable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOn
import `in`.smkt.vimana.core.analysis.EventStudy
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.core.market.CalendarView
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.BacktestLab
import `in`.smkt.vimana.core.signals.DashboardFilter
import `in`.smkt.vimana.core.signals.LabInterval
import `in`.smkt.vimana.core.signals.LabRange
import `in`.smkt.vimana.core.signals.LabRangeCheck
import `in`.smkt.vimana.core.signals.LabResult
import `in`.smkt.vimana.core.signals.LabWindow
import `in`.smkt.vimana.core.signals.ManualIdea
import `in`.smkt.vimana.core.signals.Period
import `in`.smkt.vimana.core.signals.Signal
import `in`.smkt.vimana.core.signals.YourTrade
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.SignalsState
import `in`.smkt.vimana.data.attempt
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow

class SignalsViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<Loadable<SignalsState>> = c.signals.state
        .map<SignalsState, Loadable<SignalsState>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    /** Heavy-volume and 52-week-high days in HAL's stored daily bars and what followed; null with under about a year of bars. */
    val pastDays: StateFlow<EventStudy?> = c.database.market().observeCandles(MarketKeys.SPOT, "1d")
        .map { rows -> PriceHistory.of(rows.map { it.toCore() }, IST)?.let(EventStudy::of) }
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    init {
        // Checks today's idea from stored data as soon as the tab opens (no network), so the reason shows even if
        // the phone stopped the background refresh. Update now still fetches fresh prices.
        // update() records its own outcome on the briefing card; attempt() keeps cancellation working.
        viewModelScope.launch { attempt("Signals") { c.signals.update() } }
    }

    fun setCost(paise: Long) = viewModelScope.launch { c.settings.setSignalCost(paise) }

    /** Market status and briefing windows, re-read every 30 seconds. */
    val calendar: StateFlow<CalendarView?> = kotlinx.coroutines.flow.combine(
        kotlinx.coroutines.flow.flow { while (true) { emit(Unit); kotlinx.coroutines.delay(CALENDAR_TICK_MS) } },
        c.settings.settings.map { it.holidays },
    ) { _, h -> MarketCalendar.view(ZonedDateTime.now(IST), h) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val finding = MutableStateFlow(false)

    /** Live idea on demand: refreshes, then looks once for a setup. Paper only. */
    fun findLive() = viewModelScope.launch {
        if (finding.value) return@launch
        finding.value = true
        try {
            c.refreshNow(includeSlow = false)
            message.value = c.signals.findLive()
        } finally { finding.value = false }
    }

    /** Dashboard filters (not saved; reset when the app restarts). */
    val filter = MutableStateFlow(DashboardFilter())

    fun setFilter(f: DashboardFilter) { filter.value = f }

    val lab = MutableStateFlow<LabResult?>(null)
    val labRunning = MutableStateFlow(false)

    val labError = MutableStateFlow<String?>(null)

    /** Backtest lab on stored history. 180D and 1Y first load HAL cash one-minute history (spot proxy). Read-only. */
    fun runLab(period: Period, interval: LabInterval) = viewModelScope.launch {
        if (labRunning.value) return@launch
        labError.value = null
        if (interval != LabInterval.M1) {
            val today = LocalDate.now(IST)
            runWindow(LabWindow(period.from(today) ?: today, today), interval)
            return@launch
        }
        labRunning.value = true
        try {
            c.refreshNow(includeSlow = true)
            val proxy = period == Period.D180 || period == Period.Y1
            val err = if (proxy && c.hasUpstoxToken()) c.market.loadSpotProxy() else null
            lab.value = c.signals.lab(period)
            message.value = err ?: if (lab.value == null) "The lab needs the HAL future and its option chain. Refresh on the Market tab first." else null
        } finally { labRunning.value = false }
    }

    /** Custom range: invalid dates are shown under the fields and nothing runs. */
    fun runCustomLab(from: String, to: String, interval: LabInterval) {
        when (val chk = LabRange.check(from, to, LocalDate.now(IST))) {
            is LabRangeCheck.Invalid -> labError.value = chk.message
            is LabRangeCheck.Ok -> { labError.value = null; viewModelScope.launch { runWindow(chk.window, interval) } }
        }
    }

    private suspend fun runWindow(w: LabWindow, interval: LabInterval) {
        if (labRunning.value) return
        labRunning.value = true
        try {
            c.refreshNow(includeSlow = true)
            val today = LocalDate.now(IST)
            val proxy = BacktestLab.usesProxy(w, today)
            val err = if (c.hasUpstoxToken()) c.market.loadLabBars(interval, w.from, w.to, proxy) else "Add your Upstox token in Settings to download history."
            lab.value = c.signals.labWindow(w, interval)
            labError.value = err ?: if (lab.value == null) "The lab needs the HAL future. Refresh on the Market tab first." else null
        } finally { labRunning.value = false }
    }

    /** Adds your own idea to the tracker (source Manual). */
    fun addManual(i: ManualIdea) = viewModelScope.launch {
        message.value = c.signals.addManual(i).second
    }

    /** Imports Manual ideas from CSV text. */
    fun importManual(text: String) = viewModelScope.launch {
        message.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { c.signals.importManual(text) }
    }

    /**
     * "Took it". Entry time is kept from an earlier record, else now; the exit is stamped now when first given.
     * Invalid input is reported in [message], nothing is saved.
     */
    fun recordTake(signal: Signal, entry: String, lots: String, exit: String, charges: String) = viewModelScope.launch {
        val now = Instant.now()
        val prev = (state.value as? Loadable.Ready)?.value?.takes?.get(signal.id)
        message.value = try {
            val e = Paise.of(entry)
            val n = lots.trim().toInt()
            val x = exit.trim().takeIf { it.isNotEmpty() }?.let { Paise.of(it) }
            val ch = charges.trim().takeIf { it.isNotEmpty() }?.let { Paise.of(it) } ?: Paise.ZERO
            val entryTime = prev?.entryTime ?: now
            c.signals.recordTake(YourTrade(signal.id, entryTime, e, n * signal.instrument.lotSize,
                x?.let { prev?.exitTime?.takeIf { _ -> prev.exit == x } ?: now }, x, ch))
            "Your trade saved"
        } catch (ex: IllegalArgumentException) {
            "Not saved: ${ex.message ?: "check the numbers"}"
        }
    }

    fun removeTake(signalId: Long) = viewModelScope.launch { c.signals.removeTake(signalId); message.value = "Your trade removed (kept in the audit log)" }

    /** Refreshes market data, then issues or scores signals. Never places an order. */
    fun update() = viewModelScope.launch {
        if (busy.value) return@launch
        busy.value = true
        try {
            val r = c.refreshNow(includeSlow = false)
            message.value = if (r.errors.isEmpty()) "Updated" else r.errors.joinToString("; ")
        } finally { busy.value = false }
    }
}

private const val CALENDAR_TICK_MS = 30_000L
