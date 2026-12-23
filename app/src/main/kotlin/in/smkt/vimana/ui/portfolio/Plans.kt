package `in`.smkt.vimana.ui.portfolio

import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.core.strategy.Compliance
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.core.strategy.PerformanceStats
import `in`.smkt.vimana.core.strategy.TradePlan
import `in`.smkt.vimana.data.CURRENT_STRATEGY
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PlanView
import `in`.smkt.vimana.data.PlansState
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.time.LocalDate
import `in`.smkt.vimana.ui.common.ErrorText
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.Modifier
import java.time.Instant
import java.util.Locale

/** Form input for a new plan; validation reuses [TransactionDraft] for the instrument and entry. */
data class PlanForm(
    val date: String, val type: String, val expiry: String, val strike: String, val direction: String,
    val qty: String, val entry: String, val sl: String, val t1: String, val t2: String,
    val charges: String, val lot: String, val setup: String, val notes: String,
) {
    data class Parsed(val plan: TradePlan, val instrument: Instrument, val qty: Int, val charges: Paise)

    fun date(): LocalDate = TransactionDraft.parseDate(date) ?: LocalDate.now(IST)

    fun toPlan(): Pair<Parsed?, List<String>> {
        val dir = if (direction == "SHORT") Direction.SHORT else Direction.LONG
        val draft = TransactionDraft(date, type, MarketKeys.UNDERLYING, expiry, strike, if (dir == Direction.LONG) "BUY" else "SELL", qty, entry, charges, lot)
        val errors = mutableListOf<String>()
        val t = when (val r = draft.validate()) {
            is TransactionDraft.Result.Ok -> r.transaction
            is TransactionDraft.Result.Invalid -> { errors += r.errors; null }
        }
        fun level(s: String, name: String) = if (s.isBlank()) null else runCatching { Paise.of(s) }.getOrNull().also { if (it == null) errors += "$name is not a valid price" }
        val sl = level(sl, "Stop-loss"); val a = level(t1, "T1"); val b = level(t2, "T2")
        if (setup.isBlank()) errors += "Setup name is required (used in performance by setup)"
        if (t == null || errors.isNotEmpty()) return null to errors
        val plan = TradePlan(0, CURRENT_STRATEGY, setup.trim(), dir, t.price, sl, a, b, Instant.EPOCH)
        if (plan.isComplete && !plan.isValid()) return null to listOf(
            if (dir == Direction.LONG) "For a long trade: stop-loss < entry < T1 < T2" else "For a short trade: stop-loss > entry > T1 > T2")
        return Parsed(plan, t.instrument, t.quantity, t.charges) to emptyList()
    }
}

@Composable
fun PlansCard(s: PlansState?, onNew: () -> Unit, onExit: (PlanView) -> Unit, onNote: (PlanView) -> Unit) {
    var showClosed by rememberSaveable { mutableStateOf(false) }
    SectionCard("Trade plans") {
        Note("Strategy: ${CURRENT_STRATEGY.title}")
        TextButton(onClick = onNew) { Text("New plan with entry") }
        if (s == null || s.plans.isEmpty()) { Note("No plans yet. A plan records entry, stop-loss, T1 and T2 and is never changed afterwards."); return@SectionCard }
        val (open, closed) = s.plans.partition { it.openQty > 0 }
        open.forEach { PlanRow(it, onExit, onNote) }
        if (closed.isNotEmpty()) {
            TextButton(onClick = { showClosed = !showClosed }) { Text(if (showClosed) "Hide closed plans" else "Show ${closed.size} closed plans") }
            if (showClosed) closed.forEach { PlanRow(it, onExit, onNote) }
        }
    }
}

/** Booked P&L, or what is still open. No P&L can be given when average cost was used and the position was closed elsewhere. */
private fun planResult(v: PlanView): String = when {
    v.realised != null -> IndianFormat.rupees(v.realised, showPaise = false, signed = true)
    v.openQty > 0 -> "${v.openQty} open"
    else -> "Closed outside the plan"
}

@Composable
private fun PlanRow(v: PlanView, onExit: (PlanView) -> Unit, onNote: (PlanView) -> Unit) {
    val p = v.plan
    HorizontalDivider()
    Text("#${v.entity.id} ${p.setup}: ${if (p.direction == Direction.LONG) "Long" else "Short"} ${v.instrument.label}", style = MaterialTheme.typography.bodyMedium)
    Text("Entry ${IndianFormat.price(p.entry)} · SL ${p.stopLoss?.let(IndianFormat::price) ?: "–"} · T1 ${p.target1?.let(IndianFormat::price) ?: "–"} · T2 ${p.target2?.let(IndianFormat::price) ?: "–"} · ${p.strategy.name}",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val label = when (v.evaluation.compliance) {
        Compliance.COMPLIANT -> "Strategy compliant"
        Compliance.VIOLATION -> "Strategy violation"
        Compliance.INCOMPLETE -> "Incomplete information"
        Compliance.OPEN -> if (v.evaluation.expected != null) "Exit condition met" else "Open"
    }
    ValueRow(label, planResult(v), pnlColor(v.realised))
    Note(v.evaluation.explanation)
    v.journal.forEach { Note("📝 ${it.text}") }
    Row {
        if (v.openQty > 0) TextButton(onClick = { onExit(v) }) { Text("Record exit") }
        TextButton(onClick = { onNote(v) }) { Text("Journal note") }
    }
}

@Composable
fun PerformanceCard(s: PlansState?) {
    val r = s?.report ?: return
    if (r.overall.trades == 0) return
    var bySetup by rememberSaveable { mutableStateOf(false) }
    SectionCard("Performance", trailing = "${r.overall.trades} closed plans") {
        Stats(r.overall)
        TextButton(onClick = { bySetup = !bySetup }) { Text(if (bySetup) "Hide by setup" else "By setup and strategy") }
        if (bySetup) {
            r.bySetup.forEach { (k, v) -> HorizontalDivider(); Text(k, style = MaterialTheme.typography.labelLarge); Stats(v) }
            r.byStrategy.forEach { (k, v) -> HorizontalDivider(); Text(k.title, style = MaterialTheme.typography.labelLarge); Stats(v) }
        }
    }
}

@Composable
private fun Stats(s: PerformanceStats) {
    fun pct(x: Double?) = x?.let { "%.0f%%".format(Locale.ROOT, it) }
    ValueRow("Win / loss rate", "${pct(s.winRatePct) ?: "–"} / ${pct(s.lossRatePct) ?: "–"}")
    ValueRow("Average profit / loss", "${s.averageProfit?.let { IndianFormat.rupees(it, false) } ?: "–"} / ${s.averageLoss?.let { IndianFormat.rupees(it, false) } ?: "–"}")
    fun ratio(x: Double?) = x?.let { "%.2f".format(Locale.ROOT, it) } ?: "–"
    ValueRow("Risk/reward realised (planned)", "${ratio(s.realisedRiskReward)} (${ratio(s.plannedRiskReward)})")
    ValueRow("Reached T1 / T2", "${pct(s.t1ReachedPct) ?: "–"} / ${pct(s.t2ReachedPct) ?: "–"}")
    ValueRow("Stop-loss executed per rule", pct(s.stopLossExecutionPct))
    ValueRow("Strategy compliance", "${pct(s.compliancePct) ?: "–"} (${s.compliant} ok, ${s.violations} violations, ${s.incomplete} incomplete)")
    ValueRow("Net P&L", IndianFormat.rupees(s.netPnl, false, signed = true), pnlColor(s.netPnl))
}

@Composable
fun PlanDialog(onDismiss: () -> Unit, held: String? = null, onSave: (PlanForm) -> List<String>) {
    // An immutable list, replaced on every edit, so Compose always sees the change (lint: MutableCollectionMutableState).
    var f by rememberSaveable(stateSaver = listSaver<List<String>, String>({ it }, { it })) {
        mutableStateOf(listOf(LocalDate.now(IST).toString(), "FUT", "", "", "LONG", "", "", "", "", "", "", "", "", ""))
    }
    fun set(i: Int, v: String) { f = f.toMutableList().also { it[i] = v }.toList() }
    var errors by rememberSaveable { mutableStateOf(listOf<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New trade plan") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Note("Saving also records the entry below as a new trade.")
                // Opened from a position: a plan can't be attached to trades already entered, so say the quantity will grow.
                held?.let { ErrorText("You already hold $it. Saving adds this quantity on top of it.") }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("FUT", "CE", "PE", "EQ").forEach { FilterChip(f[1] == it, { set(1, it) }, label = { Text(it) }) } }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("LONG", "SHORT").forEach { FilterChip(f[4] == it, { set(4, it) }, label = { Text(it) }) } }
                PlanField("Setup (e.g. Breakout)", f[12]) { set(12, it) }
                PlanField("Entry date (YYYY-MM-DD)", f[0]) { set(0, it) }
                if (f[1] != "EQ") PlanField("Expiry (YYYY-MM-DD)", f[2]) { set(2, it) }
                if (f[1] == "CE" || f[1] == "PE") PlanField("Strike", f[3]) { set(3, it) }
                PlanField("Quantity (units)", f[5]) { set(5, it) }
                if (f[1] != "EQ") PlanField("Lot size", f[11]) { set(11, it) }
                PlanField("Entry price", f[6]) { set(6, it) }
                PlanField("Stop-loss", f[7]) { set(7, it) }
                PlanField("Target 1", f[8]) { set(8, it) }
                PlanField("Target 2", f[9]) { set(9, it) }
                PlanField("Entry charges", f[10]) { set(10, it) }
                PlanField("Notes", f[13]) { set(13, it) }
                Note("Plan levels cannot be edited later.")
                errors.forEach { ErrorText(it) }
            }
        },
        confirmButton = { TextButton(onClick = { errors = onSave(PlanForm(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9], f[10], f[11], f[12], f[13])) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PlanField(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())

@Composable
fun ExitDialog(v: PlanView, onDismiss: () -> Unit, onSave: (LocalDate, Paise, Int, Paise) -> Unit) {
    var date by rememberSaveable { mutableStateOf(LocalDate.now(IST).toString()) }
    var price by rememberSaveable { mutableStateOf("") }
    var qty by rememberSaveable { mutableStateOf(v.openQty.toString()) }
    var charges by rememberSaveable { mutableStateOf("") }
    val d = TransactionDraft.pastDate(date)
    val p = runCatching { Paise.of(price) }.getOrNull()
    val q = qty.toIntOrNull()?.takeIf { it in 1..v.openQty }
    val c = if (charges.isBlank()) Paise.ZERO else runCatching { Paise.of(charges) }.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record exit for plan #${v.entity.id}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PlanField("Exit date (YYYY-MM-DD)", date) { date = it }
                if (TransactionDraft.isFuture(date)) ErrorText(TransactionDraft.FUTURE_DATE)
                PlanField("Exit price", price) { price = it }
                PlanField("Quantity (max ${v.openQty})", qty) { qty = it }
                PlanField("Exit charges", charges) { charges = it }
            }
        },
        confirmButton = { TextButton(enabled = d != null && p != null && q != null && c != null, onClick = { onSave(d!!, p!!, q!!, c!!) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun NoteDialog(v: PlanView, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Journal: plan #${v.entity.id}") },
        text = { PlanField("Note", text) { text = it } },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(text.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
