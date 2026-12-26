package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.ui.saveOutcome
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.ui.Loadable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.OverlapChoice
import `in`.smkt.vimana.core.portfolio.Rollover
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.ImportBatch
import `in`.smkt.vimana.data.ImportPreview
import `in`.smkt.vimana.data.PlanView
import `in`.smkt.vimana.core.journal.TradeTag
import `in`.smkt.vimana.data.PlansState
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.RemovalPlan
import java.time.LocalDate
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.toCore

class PortfolioViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<Loadable<PortfolioState>> = c.portfolio.state
        .map<PortfolioState, Loadable<PortfolioState>> { Loadable.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loadable.Loading)

    /**
     * Exit and re-entry signal for the open HAL book, from the stored daily HAL bars (split-adjusted) and the book's
     * exposure. Read only; null until there are enough bars. Recomputed only when the bars or the exposure change.
     */
    val trend: StateFlow<TrendSignal?> = c.trendSignal()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Capital and risk % for sizing on the Exit and re-entry card. */
    val settings: StateFlow<`in`.smkt.vimana.data.settings.AppSettings> = c.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), `in`.smkt.vimana.data.settings.AppSettings())

    /** HAL lot size from the latest Upstox option chain; null until one is stored. */
    val lotSize: StateFlow<Int?> = c.database.market().observeLotSize(MarketKeys.UNDERLYING)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSizing(capital: Paise?, riskBps: Int) = write("Sizing saved") { c.settings.setSizing(capital?.value, riskBps) }

    val plans: StateFlow<PlansState?> = c.plans.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Journal tags by closing-trade id. Unknown tag names (from a newer app's backup) are skipped. */
    val tags: StateFlow<Map<Long, Set<TradeTag>>> = c.database.tradeTags().observeAll()
        .map { rows -> rows.groupBy { it.txnId }.mapValues { (_, r) -> r.mapNotNull { TradeTag.of(it.tag) }.toSet() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Adds or removes one journal tag on a closing trade (audited). Tags never change any P&L. */
    fun setTag(txnId: Long, tag: TradeTag, on: Boolean) =
        write(null) { c.database.tradeTags().setWithAudit(txnId, tag.name, on, System.currentTimeMillis()) }

    /** Validates and creates a plan with its entry. Returns errors, empty on success. */
    fun createPlan(f: PlanForm): List<String> {
        val r = f.toPlan()
        if (r.second.isNotEmpty()) return r.second
        val (plan, inst, qty, charges) = r.first!!
        write("Plan and entry saved") { c.plans.create(plan, inst, f.date(), qty, charges, f.notes.trim()) }
        return emptyList()
    }

    fun recordExit(v: PlanView, date: LocalDate, price: Paise, qty: Int, charges: Paise) =
        write("Exit recorded") { c.plans.recordExit(v, date, price, qty, charges) }

    fun addNote(planId: Long, text: String) = write(null) { c.plans.addNote(planId, text) }

    /**
     * Runs a database write and reports the outcome in the snackbar (see [saveOutcome]); null [success] stays quiet.
     */
    private fun write(success: String?, block: suspend () -> Unit) = viewModelScope.launch {
        saveOutcome(success.orEmpty(), block).takeIf { it.isNotEmpty() }?.let { messages.send(it) }
    }

    /** One-off messages for a snackbar. */
    val messages = Channel<String>(Channel.BUFFERED)

    /** Rollover: both trades or neither. Returns validation errors; empty when the save was started. */
    internal fun rollover(p: Position, i: RolloverInput): List<String> {
        val check = Rollover.plan(p, i.date, i.nextExpiry, i.closePrice, i.openPrice, i.closeCharges, i.openCharges)
        if (check is Rollover.Result.Invalid) return check.errors
        write("Rolled over") { c.portfolio.rollover(p, i.date, i.nextExpiry, i.closePrice, i.openPrice, i.closeCharges, i.openCharges) }
        return emptyList()
    }

    fun add(draft: TransactionDraft): List<String> =
        when (val r = draft.validate()) {
            is TransactionDraft.Result.Invalid -> r.errors
            is TransactionDraft.Result.Ok -> {
                write("Transaction saved") { c.portfolio.add(r.transaction) }
                emptyList()
            }
        }

    fun edit(oldId: Long, draft: TransactionDraft, reason: String): List<String> {
        if (reason.isBlank()) return listOf("Give a reason for the change; it is kept in the audit log")
        return when (val r = draft.validate()) {
            is TransactionDraft.Result.Invalid -> r.errors
            is TransactionDraft.Result.Ok -> {
                write("Trade corrected. The original is kept in history as voided.") { c.portfolio.edit(oldId, r.transaction, reason) }
                emptyList()
            }
        }
    }

    /** Loads what removing [key] would void, for the confirmation dialog. */
    val removal = MutableStateFlow<RemovalPlan?>(null)
    fun prepareRemoval(key: String) = write(null) { removal.value = c.portfolio.removalPlan(key) }
    fun cancelRemoval() { removal.value = null }

    fun removePosition(plan: RemovalPlan, reason: String, confirmRealising: Boolean) = write(null) {
        removal.value = null
        val n = c.portfolio.removePosition(plan, reason, confirmRealising)
        messages.send(if (n > 0) "Position removed ($n trade(s) voided, kept in history)" else "Nothing to remove")
    }

    fun setCarriedLoss(date: LocalDate, loss: Paise, note: String) = write("Lifetime loss saved") {
        c.portfolio.setCarriedForwardLoss(date, loss, note)
    }

    fun voidAdjustment(id: Long, reason: String) = write(null) {
        messages.send(if (c.portfolio.voidAdjustment(id, reason)) "Entry removed (kept in audit log)" else "That entry was already removed")
    }

    /** Validates and saves a leg-linked price alert. Returns an error to show, or null when saved. */
    fun addAlert(legKey: String, above: Boolean, price: String, note: String): String? {
        val level = runCatching { Paise.of(price.trim()) }.getOrNull()
        if (level == null || level.value <= 0) return "Enter a price such as 4850 or 4850.50"
        write("Alert saved") { c.portfolio.addAlert(legKey, above, level, note) }
        return null
    }

    fun removeAlert(id: Long) = write("Alert removed (kept in the audit log)") { c.portfolio.removeAlert(id) }

    fun clearSamples() = write(null) { messages.send("Cleared ${c.portfolio.clearSamples()} sample rows") }

    fun void(id: Long, reason: String) = write(null) {
        messages.send(if (c.portfolio.void(id, reason)) "Transaction voided" else "Already voided")
    }

    /** Shows [text] in the snackbar, for example a file that could not be read. */
    fun say(text: String) = viewModelScope.launch { messages.send(text) }

    /** The file being checked before import; kept here so it survives the app lock. Null when none is open. */
    val importing = MutableStateFlow<ImportPreview?>(null)

    /** Reads a chosen CSV and compares it with what is recorded. Saves nothing. */
    fun checkImport(text: String) = write(null) { importing.value = withContext(Dispatchers.Default) { c.portfolio.imports.preview(text) } }

    fun chooseOverlap(key: String, choice: OverlapChoice) {
        // The choice is kept at once, so two quick taps never lose one; the figures follow for the latest choices only.
        val p = importing.value?.let { it.copy(choices = it.choices + (key to choice)) } ?: return
        importing.value = p
        write(null) {
            val next = withContext(Dispatchers.Default) { c.portfolio.imports.preview(p.file, p.choices) }
            importing.compareAndSet(p, next)
        }
    }

    fun cancelImport() { importing.value = null }

    /** True while an import is being written: a long history takes a moment, and a second tap must not start another. */
    val savingImport = MutableStateFlow(false)

    fun saveImport(p: ImportPreview, lossIncludesThem: Boolean?) {
        if (!savingImport.compareAndSet(false, true)) return
        write(null) {
            try {
                val o = withContext(Dispatchers.Default) { c.portfolio.imports.save(p, lossIncludesThem) }
                importing.value = null
                messages.send("Imported ${o.added} entries. To undo, open Journal, then Every trade")
            } finally {
                savingImport.value = false
            }
        }
    }

    /** The latest import that can be undone; null when there is none. */
    val latestImport: StateFlow<ImportBatch?> = c.portfolio.imports.latest
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun undoImport(id: Long) = write(null) {
        val o = withContext(Dispatchers.Default) { c.portfolio.imports.undo(id) }
        messages.send(buildString {
            append("Import undone: ${o.removed} entries removed")
            if (o.restored > 0) append(", ${o.restored} of yours put back")
            if (o.lossRestored) append(", lifetime loss put back")
            if (o.lossChangedSince) append(". You changed your lifetime loss since, so it was left as it is")
        })
    }

    fun settle(p: Position, underlying: Paise, charges: Paise = Paise.ZERO) = write("Expiry settlement recorded") {
        c.portfolio.settleExpiry(p, underlying, charges)
    }

    fun addAdjustment(date: LocalDate, amount: Paise, note: String) = write("Historical P&L recorded") {
        c.portfolio.addAdjustment(date, amount, note)
    }
}
