package `in`.smkt.vimana.ui.signals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.Briefing
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.signals.Scorecard
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.SignalsState
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.SignalsViewModel
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.time.format.DateTimeFormatter


@Composable
internal fun YourTradeRows(yours: ScoredSignal?, take: `in`.smkt.vimana.core.signals.YourTrade?) {
    if (take == null) return
    ValueRow("Your entry", "${IndianFormat.price(take.entry)} × ${take.quantity}")
    when (val o = yours?.outcome) {
        is Outcome.Closed -> {
            val net = IndianFormat.rupees(o.net, showPaise = false, signed = true)
            ValueRow("Your result", "$net (exit ${IndianFormat.price(o.exitPrice)})", pnlColor(o.net))
        }
        else -> ValueRow("Your result", "Open: add your exit when you close")
    }
}

@Composable
internal fun YourScorecard(s: SignalsState) {
    val sc = Scorecard.of(s.yours)
    SectionCard("Your scorecard", trailing = "what you really traded") {
        if (s.takes.isEmpty()) {
            Text("Tap Took it on a signal you trade. Comparing your results with the model shows whether losses come from the signals or the execution.",
                style = MaterialTheme.typography.bodySmall)
            return@SectionCard
        }
        ValueRow("Closed trades", sc.trades.toString())
        ValueRow("Net", IndianFormat.rupees(sc.net, showPaise = false, signed = true), pnlColor(sc.net))
        ValueRow("Win rate", sc.winRate?.let { "${pct(it)} (95% range ${pct(sc.winRateLow!!)}–${pct(sc.winRateHigh!!)})" })
        val gap = `in`.smkt.vimana.core.signals.YourTrades.gap(s.ledger, s.yours)
        ValueRow("You vs model (same signals)", gap?.let { IndianFormat.rupees(it, showPaise = false, signed = true) }, gap?.let { pnlColor(it) })
    }
}

@Composable
internal fun TakeDialog(
    s: `in`.smkt.vimana.core.signals.Signal, take: `in`.smkt.vimana.core.signals.YourTrade?, costPaise: Long,
    onDismiss: () -> Unit, onSave: (String, String, String, String) -> Unit,
) {
    fun r(p: Paise?) = p?.let { "%.2f".format(java.util.Locale.ROOT, it.value / 100.0) } ?: ""
    var entry by rememberSaveable { mutableStateOf(r(take?.entry)) }
    var lots by rememberSaveable { mutableStateOf(((take?.quantity ?: s.instrument.lotSize) / s.instrument.lotSize).toString()) }
    var exit by rememberSaveable { mutableStateOf(r(take?.exit)) }
    var charges by rememberSaveable { mutableStateOf(r(take?.charges ?: Paise(costPaise)).takeIf { it != "0.00" } ?: "") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your trade: ${s.instrument.label}") },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Your entry price (₹)", entry) { entry = it }
                NumField("Lots", lots, decimal = false) { lots = it }
                NumField("Your exit price (₹, leave blank if open)", exit) { exit = it }
                NumField("Charges (₹)", charges) { charges = it }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onSave(entry, lots, exit, charges) }) { Text("Save") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun NumField(label: String, value: String, decimal: Boolean = true, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))

@Composable
internal fun ScorecardCard(title: String, items: List<ScoredSignal>, costPaise: Long, events: Map<java.time.LocalDate, List<String>> = emptyMap()) {
    val sc = Scorecard.of(items)
    SectionCard(title, trailing = if (costPaise > 0) "after charges" else "before charges") {
        if (sc.trades == 0) {
            Text("No closed signals yet. The forward test needs at least 60 sessions, including a falling month, before the numbers mean anything.",
                style = MaterialTheme.typography.bodySmall)
        } else {
            ValueRow("Closed trades", "${sc.trades} (too few to judge before 60 sessions)")
            ValueRow("Win rate", sc.winRate?.let { "${pct(it)} (95% range ${pct(sc.winRateLow!!)}–${pct(sc.winRateHigh!!)})" })
            ValueRow("Net", IndianFormat.rupees(sc.net, showPaise = false, signed = true), pnlColor(sc.net))
            ValueRow("Profit factor", sc.profitFactor?.let { String.format(java.util.Locale.ROOT, "%.2f", it) })
            ValueRow("Average R", sc.averageR?.let { String.format(java.util.Locale.ROOT, "%.2f", it) })
            ValueRow("Max drawdown", IndianFormat.rupees(Paise(-sc.maxDrawdown.value), showPaise = false))
        }
        ValueRow("Unscored / not taken", "${sc.unscored} / ${sc.notTaken}")
        val onEvents = items.filter { it.outcome is Outcome.Closed && it.signal.issuedAt.atZone(IST).toLocalDate() in events }
        if (onEvents.isNotEmpty()) {
            val ev = Scorecard.of(onEvents)
            ValueRow("On possible event days", "${ev.trades} · ${IndianFormat.rupees(ev.net, showPaise = false, signed = true)}", pnlColor(ev.net))
        }
        RegimeRows(items)
    }
}

@Composable
internal fun CostCard(costPaise: Long, onCost: (Long) -> Unit) {
    var text by rememberSaveable(costPaise) { mutableStateOf(if (costPaise > 0) (costPaise / PERCENT).toString() else "") }
    SectionCard("Charges per trade") {
        Text("Your estimate of brokerage, taxes and fees for one round trip of 1 lot. It is deducted only from results locked after you set it.",
            style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it.filter(Char::isDigit).take(6) }, label = { Text("₹ per trade") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { onCost((text.toLongOrNull() ?: 0) * PERCENT) }) { Text("Save") }
        }
    }
}

@Composable
internal fun LedgerRow(x: ScoredSignal) {
    val o = x.outcome
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${x.signal.issuedAt.atZone(IST).format(DAY)} · ${x.signal.instrument.label}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        val net = (o as? Outcome.Closed)?.net
        Text(net?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: status(o),
            color = net?.let { pnlColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}


@Composable
internal fun LiveCard(l: `in`.smkt.vimana.core.signals.LiveBriefing) {
    SectionCard("Live briefing", trailing = "as of ${l.lastTime.atZone(IST).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))}") {
        ValueRow("Future", rs(l.last))
        ValueRow("VWAP", l.vwap?.let { "${rs(it)} · price ${if (l.last >= it) "above" else "below"}" })
        ValueRow("Opening range 09:15–09:30", if (!l.openingRangeDone) "Forming" else "${rs(l.openingLow!!)} – ${rs(l.openingHigh!!)}")
        ValueRow("OI change vs yesterday", l.oiChange?.let { (if (it >= 0) "+" else "−") + IndianFormat.group(kotlin.math.abs(it)) })
        ValueRow("ATM IV change today", l.ivChange?.let { String.format(java.util.Locale.ROOT, "%+.1f pts", it) })
        if (l.breaks.isEmpty()) Text("No pivot level crossed yet today.", style = MaterialTheme.typography.bodySmall)
        l.breaks.forEach {
            val at = it.time.atZone(IST).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
            Text("$at · crossed ${if (it.upward) "above" else "below"} ${it.name} ${rs(it.level)}", style = MaterialTheme.typography.bodySmall)
        }
        Text("The live briefing manages the day's open trade. Live suggestions are paper only until 30 have been scored.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PostCard(p: `in`.smkt.vimana.core.signals.PostMarketBriefing) {
    SectionCard("Post-market briefing", trailing = p.day.format(DAY)) {
        ValueRow("Future O / H / L / C", "${rs(p.open)} / ${rs(p.high)} / ${rs(p.low)} / ${rs(p.close)}")
        ValueRow("Next pivot", rs(p.next.pivot))
        ValueRow("Next R1 / R2", "${rs(p.next.r1)} / ${rs(p.next.r2)}")
        ValueRow("Next S1 / S2", "${rs(p.next.s1)} / ${rs(p.next.s2)}")
        ValueRow("Draft for tomorrow", p.draft.bias.label)
        p.draft.signal?.let {
            ValueRow("Draft futures zone", "${IndianFormat.price(it.entryLow)} – ${IndianFormat.price(it.entryHigh)}, stop ${IndianFormat.price(it.stop)}")
        }
        p.draft.optionSignal?.let { ValueRow("Draft option", it.instrument.label) }
        Text("A draft only. Tomorrow's pre-market briefing confirms or cancels it with the final data; it never becomes a trade by itself.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


/** Results per regime tag, shown only when at least one signal has closed. */
@Composable
internal fun RegimeRows(items: List<ScoredSignal>) {
    val groups = `in`.smkt.vimana.core.signals.Replay.byRegime(items).filterValues { it.trades > 0 }
    if (groups.isEmpty()) return
    Text("By regime", style = MaterialTheme.typography.labelLarge)
    groups.forEach { (regime, sc) ->
        val pf = sc.profitFactor?.let { String.format(java.util.Locale.ROOT, "PF %.2f", it) } ?: "PF —"
        ValueRow(regime, "${sc.trades} · ${IndianFormat.rupees(sc.net, showPaise = false, signed = true)} · $pf", pnlColor(sc.net))
    }
}

@Composable
internal fun ReplayCard(ui: ReplayUi) {
    SectionCard("Replay on past data", trailing = "futures only") {
        Text("Runs rule v3.0 day by day on stored history of the current HAL future, using only data available before each morning. " +
            "It is a replay, not the forward test, and is never added to the ledger. Past option prices are not stored, so options are not replayed.",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = ui.run, enabled = !ui.running) { Text(if (ui.running) "Loading data and replaying…" else "Run replay") }
        val r = ui.result ?: return@SectionCard
        val sc = Scorecard.of(r.items)
        val from = r.from
        val to = r.to
        ValueRow("Period", if (from == null || to == null) null else "${from.format(DAY)} – ${to.format(DAY)}")
        ValueRow("Sessions / no-trade days", "${r.sessions} / ${r.noTradeDays}")
        ValueRow("Closed trades", sc.trades.toString())
        ValueRow("Win rate", sc.winRate?.let { "${pct(it)} (95% range ${pct(sc.winRateLow!!)}–${pct(sc.winRateHigh!!)})" })
        ValueRow("Net", IndianFormat.rupees(sc.net, showPaise = false, signed = true), pnlColor(sc.net))
        ValueRow("Profit factor", sc.profitFactor?.let { String.format(java.util.Locale.ROOT, "%.2f", it) })
        ValueRow("Average R", sc.averageR?.let { String.format(java.util.Locale.ROOT, "%.2f", it) })
        ValueRow("Max drawdown", IndianFormat.rupees(Paise(-sc.maxDrawdown.value), showPaise = false))
        ValueRow("Still open / unscored / not taken",
            "${r.items.count { it.outcome is Outcome.Live || it.outcome is Outcome.Waiting }} / ${sc.unscored} / ${sc.notTaken}")
        RegimeRows(r.items)
    }
}
