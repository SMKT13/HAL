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
import `in`.smkt.vimana.core.signals.LiveRule
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.signals.Scorecard
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.SignalsState
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.signals.SignalsViewModel
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.pnlColor
import java.time.format.DateTimeFormatter
import `in`.smkt.vimana.core.signals.LiveBriefing
import `in`.smkt.vimana.core.signals.PostMarketBriefing
import `in`.smkt.vimana.core.signals.Replay
import `in`.smkt.vimana.core.signals.Signal
import `in`.smkt.vimana.core.signals.YourTrade
import `in`.smkt.vimana.core.signals.YourTrades
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import java.util.Locale


@Composable
internal fun YourTradeRows(yours: ScoredSignal?, take: YourTrade?) {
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
        val gap = YourTrades.gap(s.ledger, s.yours)
        ValueRow("You vs model (same signals)", gap?.let { IndianFormat.rupees(it, showPaise = false, signed = true) }, gap?.let { pnlColor(it) })
    }
}

@Composable
internal fun TakeDialog(
    s: Signal, take: YourTrade?, costPaise: Long,
    onDismiss: () -> Unit, onSave: (String, String, String, String) -> Unit,
) {
    fun r(p: Paise?) = p?.let { "%.2f".format(Locale.ROOT, it.value / 100.0) } ?: ""
    var entry by rememberSaveable { mutableStateOf(r(take?.entry)) }
    var lots by rememberSaveable { mutableStateOf(((take?.quantity ?: s.instrument.lotSize) / s.instrument.lotSize).toString()) }
    var exit by rememberSaveable { mutableStateOf(r(take?.exit)) }
    var charges by rememberSaveable { mutableStateOf(r(take?.charges ?: Paise(costPaise)).takeIf { it != "0.00" } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your trade: ${s.instrument.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Your entry price (₹)", entry) { entry = it }
                NumField("Lots", lots, decimal = false) { lots = it }
                NumField("Your exit price (₹, leave blank if open)", exit) { exit = it }
                NumField("Charges (₹)", charges) { charges = it }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(entry, lots, exit, charges) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun NumField(label: String, value: String, decimal: Boolean = true, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))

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
    val net = (o as? Outcome.Closed)?.net
    LabelValue(
        label = { Text("${x.signal.issuedAt.atZone(IST).format(DAY)} · ${x.signal.instrument.label}", style = MaterialTheme.typography.bodyMedium) },
        value = {
            Text(net?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: status(o),
                color = net?.let { pnlColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        },
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}


@Composable
internal fun LiveCard(l: LiveBriefing) {
    SectionCard("Live briefing", trailing = "as of ${l.lastTime.atZone(IST).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))}") {
        ValueRow("Future", rs(l.last))
        ValueRow("VWAP", l.vwap?.let { "${rs(it)} · price ${if (l.last >= it) "above" else "below"}" })
        ValueRow("Opening range 09:15–09:30", if (!l.openingRangeDone) "Forming" else "${rs(l.openingLow!!)} – ${rs(l.openingHigh!!)}")
        ValueRow("OI change vs yesterday", l.oiChange?.let { (if (it >= 0) "+" else "−") + IndianFormat.group(kotlin.math.abs(it)) })
        ValueRow("ATM IV change today", l.ivChange?.let { IndianFormat.signed(it, 1) + " pts" })
        if (l.breaks.isEmpty()) Text("No pivot level crossed yet today.", style = MaterialTheme.typography.bodySmall)
        l.breaks.forEach {
            val at = it.time.atZone(IST).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
            Text("$at · crossed ${if (it.upward) "above" else "below"} ${it.name} ${rs(it.level)}", style = MaterialTheme.typography.bodySmall)
        }
        Text("The live briefing manages the day's open trade. Live suggestions are paper only until ${LiveRule.PAPER_UNTIL} have been scored.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PostCard(p: PostMarketBriefing) {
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
        Text("Saved as a Post-market idea on paper and scored from the next session. " +
            "Tomorrow's pre-market briefing works out its own plan from the final data.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


/** Results per regime tag, shown only when at least one signal has closed. */
@Composable
internal fun RegimeRows(items: List<ScoredSignal>) {
    val groups = Replay.byRegime(items).filterValues { it.trades > 0 }
    if (groups.isEmpty()) return
    Text("By regime", style = MaterialTheme.typography.labelLarge)
    groups.forEach { (regime, sc) ->
        val pf = sc.profitFactor?.let { String.format(Locale.ROOT, "PF %.2f", it) } ?: "PF —"
        ValueRow(regime, "${sc.trades} · ${IndianFormat.rupees(sc.net, showPaise = false, signed = true)} · $pf", pnlColor(sc.net))
    }
}
