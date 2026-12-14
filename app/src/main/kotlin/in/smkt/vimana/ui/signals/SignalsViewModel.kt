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

class SignalsViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<Loadable<`in`.smkt.vimana.data.SignalsState>> = c.signals.state
        .map<`in`.smkt.vimana.data.SignalsState, Loadable<`in`.smkt.vimana.data.SignalsState>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val busy = kotlinx.coroutines.flow.MutableStateFlow(false)
    val message = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    init {
        // Checks today's idea from stored data as soon as the tab opens (no network), so the reason shows even if
        // the phone stopped the background refresh. Update now still fetches fresh prices.
        viewModelScope.launch { runCatching { c.signals.update() } }
    }

    fun setCost(paise: Long) = viewModelScope.launch { c.settings.setSignalCost(paise) }

    /** Market status and briefing windows, re-read every 30 seconds. */
    val calendar: StateFlow<`in`.smkt.vimana.core.market.CalendarView?> = kotlinx.coroutines.flow.combine(
        kotlinx.coroutines.flow.flow { while (true) { emit(Unit); kotlinx.coroutines.delay(CALENDAR_TICK_MS) } },
        c.settings.settings.map { it.holidays },
    ) { _, h -> `in`.smkt.vimana.core.market.MarketCalendar.view(java.time.ZonedDateTime.now(`in`.smkt.vimana.data.IST), h) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val finding = kotlinx.coroutines.flow.MutableStateFlow(false)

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
    val filter = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.core.signals.DashboardFilter())

    fun setFilter(f: `in`.smkt.vimana.core.signals.DashboardFilter) { filter.value = f }

    val lab = kotlinx.coroutines.flow.MutableStateFlow<`in`.smkt.vimana.core.signals.LabResult?>(null)
    val labRunning = kotlinx.coroutines.flow.MutableStateFlow(false)

    val labError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Backtest lab on stored history. 180D and 1Y first load HAL cash one-minute history (spot proxy). Read-only. */
    fun runLab(period: `in`.smkt.vimana.core.signals.Period, interval: `in`.smkt.vimana.core.signals.LabInterval) = viewModelScope.launch {
        if (labRunning.value) return@launch
        labError.value = null
        if (interval != `in`.smkt.vimana.core.signals.LabInterval.M1) {
            val today = java.time.LocalDate.now(`in`.smkt.vimana.data.IST)
            runWindow(`in`.smkt.vimana.core.signals.LabWindow(period.from(today) ?: today, today), interval)
            return@launch
        }
        labRunning.value = true
        try {
            c.refreshNow(includeSlow = true)
            val proxy = period == `in`.smkt.vimana.core.signals.Period.D180 || period == `in`.smkt.vimana.core.signals.Period.Y1
            val err = if (proxy && c.hasUpstoxToken()) c.market.loadSpotProxy() else null
            lab.value = c.signals.lab(period)
            message.value = err ?: if (lab.value == null) "The lab needs the HAL future and its option chain. Refresh on the Analysis tab first." else null
        } finally { labRunning.value = false }
    }

    /** Custom range: invalid dates are shown under the fields and nothing runs. */
    fun runCustomLab(from: String, to: String, interval: `in`.smkt.vimana.core.signals.LabInterval) {
        when (val chk = `in`.smkt.vimana.core.signals.LabRange.check(from, to, java.time.LocalDate.now(`in`.smkt.vimana.data.IST))) {
            is `in`.smkt.vimana.core.signals.LabRangeCheck.Invalid -> labError.value = chk.message
            is `in`.smkt.vimana.core.signals.LabRangeCheck.Ok -> { labError.value = null; viewModelScope.launch { runWindow(chk.window, interval) } }
        }
    }

    private suspend fun runWindow(w: `in`.smkt.vimana.core.signals.LabWindow, interval: `in`.smkt.vimana.core.signals.LabInterval) {
        if (labRunning.value) return
        labRunning.value = true
        try {
            c.refreshNow(includeSlow = true)
            val today = java.time.LocalDate.now(`in`.smkt.vimana.data.IST)
            val proxy = `in`.smkt.vimana.core.signals.BacktestLab.usesProxy(w, today)
            val err = if (c.hasUpstoxToken()) c.market.loadLabBars(interval, w.from, w.to, proxy) else "Add your Upstox token in Settings to download history."
            lab.value = c.signals.labWindow(w, interval)
            labError.value = err ?: if (lab.value == null) "The lab needs the HAL future. Refresh on the Analysis tab first." else null
        } finally { labRunning.value = false }
    }

    /** Adds your own idea to the tracker (source Manual). */
    fun addManual(i: `in`.smkt.vimana.core.signals.ManualIdea) = viewModelScope.launch {
        message.value = c.signals.addManual(i).second
    }

    /** Imports Manual ideas from CSV text. */
    fun importManual(text: String) = viewModelScope.launch { message.value = c.signals.importManual(text) }

    /**
     * "Took it". Entry time is kept from an earlier record, else now; the exit is stamped now when first given.
     * Invalid input is reported in [message], nothing is saved.
     */
    fun recordTake(signal: `in`.smkt.vimana.core.signals.Signal, entry: String, lots: String, exit: String, charges: String) = viewModelScope.launch {
        val now = java.time.Instant.now()
        val prev = (state.value as? Loadable.Ready)?.value?.takes?.get(signal.id)
        message.value = try {
            val e = `in`.smkt.vimana.core.money.Paise.of(entry)
            val n = lots.trim().toInt()
            val x = exit.trim().takeIf { it.isNotEmpty() }?.let { `in`.smkt.vimana.core.money.Paise.of(it) }
            val ch = charges.trim().takeIf { it.isNotEmpty() }?.let { `in`.smkt.vimana.core.money.Paise.of(it) } ?: `in`.smkt.vimana.core.money.Paise.ZERO
            val entryTime = prev?.entryTime ?: now
            c.signals.recordTake(`in`.smkt.vimana.core.signals.YourTrade(signal.id, entryTime, e, n * signal.instrument.lotSize,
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
