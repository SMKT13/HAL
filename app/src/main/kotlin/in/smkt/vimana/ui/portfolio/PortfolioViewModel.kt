package `in`.smkt.vimana.ui.portfolio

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
