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
import kotlinx.coroutines.flow.first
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
    fun setPhoneAlerts(v: Boolean) = viewModelScope.launch { c.settings.setPhoneAlerts(v) }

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

    val geminiMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    fun connectGemini(key: String, model: String) = viewModelScope.launch {
        busy.value = true
        geminiMessage.value = "Checking key…"
        geminiMessage.value = c.connectGemini(key, model) ?: "Gemini connected. Turn on \"Use Gemini for answers\" below to use it."
        busy.value = false
    }
    fun setGeminiModel(model: String) = viewModelScope.launch {
        busy.value = true
        geminiMessage.value = "Checking model…"
        geminiMessage.value = c.setGeminiModel(model) ?: "Model changed to ${model.trim()}."
        busy.value = false
    }
    fun disconnectGemini() = viewModelScope.launch {
        c.disconnectGemini()
        geminiMessage.value = "Gemini key removed from this device."
    }

    // ---- Backup and restore ----
    val backupMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val restorePreview = kotlinx.coroutines.flow.MutableStateFlow<Pair<`in`.smkt.vimana.data.backup.BackupPreview, kotlinx.serialization.json.JsonObject>?>(null)
    private var exportPassword: CharArray? = null

    fun prepareExport(password: String) { exportPassword = password.toCharArray() }

    fun writeBackup(uri: android.net.Uri?, resolver: android.content.ContentResolver, appVersion: String) = viewModelScope.launch {
        val pw = exportPassword; exportPassword = null
        if (uri == null || pw == null) { pw?.fill(' '); return@launch }
        busy.value = true
        backupMessage.value = "Creating backup…"
        backupMessage.value = try {
            val bytes = c.backup.export(pw, appVersion)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            }
            "Backup saved (${bytes.size / 1024} KB). Keep the password safe: it cannot be recovered."
        } catch (e: `in`.smkt.vimana.core.backup.BackupException) { e.message } catch (e: Exception) { "Could not save the backup: ${e.javaClass.simpleName}" }
        finally { pw.fill(' '); busy.value = false }
    }

    fun readBackup(uri: android.net.Uri, password: String, resolver: android.content.ContentResolver) = viewModelScope.launch {
        busy.value = true
        backupMessage.value = "Reading backup…"
        val pw = password.toCharArray()
        try {
            val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { resolver.openInputStream(uri)!!.use { it.readBytes() } }
            restorePreview.value = c.backup.read(bytes, pw)
            backupMessage.value = null
        } catch (e: `in`.smkt.vimana.core.backup.BackupException) { backupMessage.value = e.message } catch (e: Exception) {
            backupMessage.value = "Could not read the file: ${e.javaClass.simpleName}"
        } finally { pw.fill(' '); busy.value = false }
    }

    fun confirmRestore() = viewModelScope.launch {
        val p = restorePreview.value ?: return@launch
        restorePreview.value = null
        busy.value = true
        backupMessage.value = try { c.backup.restore(p.second); "Backup restored." } catch (e: Exception) { "Restore failed and nothing was changed: ${e.javaClass.simpleName}" }
        busy.value = false
    }
    fun cancelRestore() { restorePreview.value = null }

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
        write("Plan and entry saved") { c.plans.create(plan, inst, f.date(), qty, charges, f.notes.trim()) }
        return emptyList()
    }

    fun recordExit(v: `in`.smkt.vimana.data.PlanView, date: java.time.LocalDate, price: `in`.smkt.vimana.core.money.Paise, qty: Int, charges: `in`.smkt.vimana.core.money.Paise) =
        write("Exit recorded") { c.plans.recordExit(v, date, price, qty, charges) }

    fun addNote(planId: Long, text: String) = write(null) { c.plans.addNote(planId, text) }

    /**
     * Runs a database write and reports the outcome in the snackbar. A failure (for example a
     * storage error) is shown to the owner instead of crashing the app; nothing is half-written
     * because each write is a single database transaction.
     */
    private fun write(success: String?, block: suspend () -> Unit) = viewModelScope.launch {
        runCatching { block() }
            .onSuccess { success?.let { messages.send(it) } }
            .onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                messages.send("Not saved: ${e.message ?: e.javaClass.simpleName}")
            }
    }

    /** One-off messages for a snackbar. */
    val messages = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.BUFFERED)

    /** Rollover: both trades or neither. Returns validation errors; empty when the save was started. */
    internal fun rollover(p: `in`.smkt.vimana.core.accounting.Position, i: `in`.smkt.vimana.ui.portfolio.RolloverInput): List<String> {
        val check = `in`.smkt.vimana.core.portfolio.Rollover.plan(p, i.date, i.nextExpiry, i.closePrice, i.openPrice, i.closeCharges, i.openCharges)
        if (check is `in`.smkt.vimana.core.portfolio.Rollover.Result.Invalid) return check.errors
        write("Rolled over") { c.portfolio.rollover(p, i.date, i.nextExpiry, i.closePrice, i.openPrice, i.closeCharges, i.openCharges) }
        return emptyList()
    }

    fun add(draft: `in`.smkt.vimana.core.portfolio.TransactionDraft): List<String> =
        when (val r = draft.validate()) {
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Invalid -> r.errors
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok -> {
                write("Transaction saved") { c.portfolio.add(r.transaction) }
                emptyList()
            }
        }

    fun edit(oldId: Long, draft: `in`.smkt.vimana.core.portfolio.TransactionDraft, reason: String): List<String> {
        if (reason.isBlank()) return listOf("Give a reason for the change; it is kept in the audit log")
        return when (val r = draft.validate()) {
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Invalid -> r.errors
            is `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok -> {
                viewModelScope.launch {
                    runCatching { c.portfolio.edit(oldId, r.transaction, reason) }
                        .onSuccess { messages.send("Trade corrected. The original is kept in history as voided.") }
                        .onFailure { messages.send(it.message ?: "Could not edit") }
                }
                emptyList()
            }
        }
    }

    /** Loads what removing [key] would void, for the confirmation dialog. */
    val removal = kotlinx.coroutines.flow.MutableStateFlow<`in`.smkt.vimana.data.RemovalPlan?>(null)
    fun prepareRemoval(key: String) = write(null) { removal.value = c.portfolio.removalPlan(key) }
    fun cancelRemoval() { removal.value = null }

    fun removePosition(plan: `in`.smkt.vimana.data.RemovalPlan, reason: String, confirmRealising: Boolean) = viewModelScope.launch {
        removal.value = null
        runCatching { c.portfolio.removePosition(plan, reason, confirmRealising) }
            .onSuccess { n -> messages.send(if (n > 0) "Position removed ($n trade(s) voided, kept in history)" else "Nothing to remove") }
            .onFailure { messages.send(it.message ?: "Could not remove") }
    }

    fun setCarriedLoss(date: java.time.LocalDate, loss: `in`.smkt.vimana.core.money.Paise, note: String) = viewModelScope.launch {
        runCatching { c.portfolio.setCarriedForwardLoss(date, loss, note) }
            .onSuccess { messages.send("Lifetime loss saved") }.onFailure { messages.send(it.message ?: "Could not save") }
    }

    fun voidAdjustment(id: Long, reason: String) = write("Entry removed (kept in audit log)") {
        c.portfolio.voidAdjustment(id, reason)
    }

    /** Validates and saves a leg-linked price alert. Returns an error to show, or null when saved. */
    fun addAlert(legKey: String, above: Boolean, price: String, note: String): String? {
        val level = runCatching { `in`.smkt.vimana.core.money.Paise.of(price.trim()) }.getOrNull()
        if (level == null || level.value <= 0) return "Enter a price such as 4850 or 4850.50"
        write("Alert saved") { c.portfolio.addAlert(legKey, above, level, note) }
        return null
    }

    fun removeAlert(id: Long) = write("Alert removed (kept in the audit log)") { c.portfolio.removeAlert(id) }

    fun clearSamples() = write(null) { messages.send("Cleared ${c.portfolio.clearSamples()} sample rows") }

    fun void(id: Long, reason: String) = write(null) {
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

    fun settle(p: `in`.smkt.vimana.core.accounting.Position, underlying: `in`.smkt.vimana.core.money.Paise) = write("Expiry settlement recorded") {
        c.portfolio.settleExpiry(p, underlying)
    }

    fun addAdjustment(date: java.time.LocalDate, amount: `in`.smkt.vimana.core.money.Paise, note: String) = write("Historical P&L recorded") {
        c.portfolio.addAdjustment(date, amount, note)
    }
}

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

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AskViewModel(private val c: AppContainer) : ViewModel() {
    data class Pending(val question: String, val mode: `in`.smkt.vimana.core.ask.AskMode, val topics: List<`in`.smkt.vimana.core.ask.Topic>)

    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val mode = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.core.ask.AskMode.STANDARD)
    val busy = kotlinx.coroutines.flow.MutableStateFlow(false)
    val pending = kotlinx.coroutines.flow.MutableStateFlow<Pending?>(null)
    /** Question handed over from the Plan tab, shown in the input box; take it once. */
    val prefill: StateFlow<String?> = c.askPrefill
    fun consumePrefill() { c.askPrefill.value = null }
    private val conversationId = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)

    private val analysis = `in`.smkt.vimana.ui.analysis.analysisStateFlow(c.database, kotlinx.coroutines.flow.flowOf(`in`.smkt.vimana.core.analysis.ChartRange.M3))
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val portfolio = c.portfolio.state.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val plans = c.plans.state.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val messages: StateFlow<List<`in`.smkt.vimana.data.db.ChatMessageEntity>> = conversationId
        .flatMapLatest { id -> if (id == null) kotlinx.coroutines.flow.flowOf(emptyList()) else c.ask.conversation(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Completes once history is loaded (or cleared), so a quick first question is never lost or sent to a hidden chat. */
    private val ready = kotlinx.coroutines.CompletableDeferred<Unit>()

    init {
        viewModelScope.launch {
            try {
                val s = c.settings.settings.first()
                if (!s.keepChatHistory) c.ask.deleteAll()
                conversationId.value = c.ask.conversationIds().first().firstOrNull() ?: System.currentTimeMillis()
            } finally { ready.complete(Unit) }
        }
    }

    fun send(question: String, choice: `in`.smkt.vimana.data.ask.ShareChoice = `in`.smkt.vimana.data.ask.ShareChoice.ASK, modeOverride: `in`.smkt.vimana.core.ask.AskMode? = null) {
        val q = question.trim()
        if (q.isEmpty() || busy.value) return
        val m = modeOverride ?: mode.value
        pending.value = null
        viewModelScope.launch {
            busy.value = true
            try {
                ready.await()
                val cid = conversationId.value ?: System.currentTimeMillis().also { conversationId.value = it }
                val sections = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    `in`.smkt.vimana.data.ask.AskContext.build(analysis.value, portfolio.value, plans.value)
                }
                when (val o = c.ask.ask(cid, q, m, settings.value, sections, choice)) {
                    is `in`.smkt.vimana.data.ask.AskOutcome.NeedsConsent -> pending.value = Pending(q, m, o.privateTopics)
                    `in`.smkt.vimana.data.ask.AskOutcome.Answered -> Unit
                }
            } finally { busy.value = false }
        }
    }

    fun answerConsent(choice: `in`.smkt.vimana.data.ask.ShareChoice) {
        val p = pending.value ?: return
        send(p.question, choice, p.mode)
    }
    fun dismissConsent() { pending.value = null }

    fun newChat() = viewModelScope.launch {
        if (!settings.value.keepChatHistory) conversationId.value?.let { c.ask.delete(it) }
        conversationId.value = System.currentTimeMillis()
    }
}

class NotificationsViewModel(private val c: AppContainer) : ViewModel() {
    val items = c.database.notifications().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val unread = c.database.notifications().observeUnread().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    fun markAllRead() = viewModelScope.launch { c.database.notifications().markAllRead() }
    /** Latest stored HAL spot quote, for the small ticker in the top bar. */
    val spot = c.database.market().observeQuotes()
        .map { q -> q.firstOrNull { it.instrumentKey == `in`.smkt.vimana.core.market.MarketKeys.SPOT } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

fun vimanaViewModelFactory(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
    initializer { NotificationsViewModel(c) }
    initializer { AskViewModel(c) }
    initializer { SettingsViewModel(c) }
    initializer { PortfolioViewModel(c) }
    initializer { AnalysisViewModel(c) }
    initializer { PlanViewModel(c) }
    initializer { SignalsViewModel(c) }
    initializer { `in`.smkt.vimana.ui.signals.AiBriefingViewModel(c) }
}
