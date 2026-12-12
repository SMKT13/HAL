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

private val DAY = DateTimeFormatter.ofPattern("d MMM")
private val TIME = DateTimeFormatter.ofPattern("d MMM HH:mm")
private const val PERCENT = 100

@Composable
fun SignalsScreen(factory: ViewModelProvider.Factory) {
    val vm: SignalsViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsState()
    val settings by vm.settings.collectAsState()
    val busy by vm.busy.collectAsState()
    val msg by vm.message.collectAsState()
    when (val s = state) {
        Loadable.Loading -> LoadingSkeleton()
        is Loadable.Ready -> SignalsContent(s.value, settings.signalCostPaise, busy, msg, vm::update, vm::setCost)
    }
}

@Composable
private fun SignalsContent(s: SignalsState, costPaise: Long, busy: Boolean, msg: String?, onUpdate: () -> Unit, onCost: (Long) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Experimental, rule ${RuleVersion.V3_0.id}. Suggestions only: you place any order yourself. 1 lot of the nearest monthly " +
                    "future (longs only) and a bought at-the-money monthly CE or PE. Exit at the stop or Target 2; " +
                    "once Target 1 is passed it becomes the stop. Results lock when a trade ends.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onUpdate, enabled = !busy) { Text(if (busy) "Updating…" else "Update now") }
                msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)) }
            }
        }
        item { BriefingCard(s.briefing, s.contract?.label) }
        val latestDay = s.ledger.firstOrNull()?.signal?.issuedAt?.atZone(IST)?.toLocalDate()
        s.ledger.filter { it.signal.issuedAt.atZone(IST).toLocalDate() == latestDay }.forEach { x -> item(key = "card-${x.signal.id}") { SignalCard(x) } }
        item { ScorecardCard("Futures scorecard", Scorecard.of(s.ledger.filter { !it.signal.isOption }), costPaise) }
        item { ScorecardCard("Options scorecard", Scorecard.of(s.ledger.filter { it.signal.isOption }), costPaise) }
        item { CostCard(costPaise, onCost) }
        if (s.ledger.isNotEmpty()) {
            item { Text("Ledger", style = MaterialTheme.typography.titleMedium) }
            items(s.ledger, key = { it.signal.id }) { LedgerRow(it) }
        }
    }
}

@Composable
private fun BriefingCard(b: Briefing?, contract: String?) {
    if (b == null) {
        EmptyState("No briefing yet", "Needs Upstox data for the HAL future and its option chain. Tap Update now.")
        return
    }
    SectionCard("Pre-market briefing", trailing = contract) {
        ValueRow("Bias", b.bias.label)
        ValueRow("Regime", b.regime)
        val lv = b.levels
        ValueRow("Pivot", lv?.pivot?.let(::rs))
        ValueRow("R1 / R2", lv?.let { "${rs(it.r1)} / ${rs(it.r2)}" })
        ValueRow("S1 / S2", lv?.let { "${rs(it.s1)} / ${rs(it.s2)}" })
        ValueRow("Spot 20-day average", b.sma20?.let(::rs))
        b.reasons.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text("GIFT Nifty, global cues and IV percentile: unavailable (no permitted source yet).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SignalCard(x: ScoredSignal) {
    val s = x.signal
    val riskPerLot = s.riskAtStop
    val title = if (s.isOption) "Option" else "Futures"
    SectionCard("$title signal · ${s.issuedAt.atZone(IST).format(DAY)}", trailing = status(x.outcome)) {
        if (s.isOption) {
            ValueRow("Contract", "Buy ${s.instrument.label} · lot ${s.instrument.lotSize}")
            Text("Levels below are on ${s.levelsOn?.label}. Most you can lose is the premium paid.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            ValueRow("Contract", "${s.instrument.label} · ${s.side.name.lowercase().replaceFirstChar { it.uppercase() }} · lot ${s.instrument.lotSize}")
        }
        ValueRow("Entry zone", "${IndianFormat.price(s.entryLow)} – ${IndianFormat.price(s.entryHigh)}")
        ValueRow("Stop-loss", IndianFormat.price(s.stop))
        val long = s.levelSide == `in`.smkt.vimana.core.strategy.Direction.LONG
        val edge = if (long) s.entryHigh.value else s.entryLow.value
        val risk = kotlin.math.abs(edge - s.stop.value)
        ValueRow("Target 1", "${IndianFormat.price(s.target1)} · ${rr(kotlin.math.abs(s.target1.value - edge), risk)}")
        ValueRow("Target 2", "${IndianFormat.price(s.target2)} · ${rr(kotlin.math.abs(s.target2.value - edge), risk)}")
        if (!s.isOption) ValueRow("Risk per lot", IndianFormat.rupees(riskPerLot, showPaise = false))
        ValueRow("Entry valid", s.validity.label)
        when (val o = x.outcome) {
            is Outcome.Live -> {
                val px = o.entryPrice?.let(IndianFormat::price) ?: "price not stored yet"
                ValueRow("Filled", "$px at ${o.entryTime.atZone(IST).format(TIME)}")
            }
            is Outcome.Closed -> {
                ValueRow("Filled", "${IndianFormat.price(o.entryPrice)} at ${o.entryTime.atZone(IST).format(TIME)}")
                ValueRow("Exit", "${IndianFormat.price(o.exitPrice)} · ${o.reason.label} · ${o.exitTime.atZone(IST).format(TIME)}")
                ValueRow("Result", IndianFormat.rupees(o.net, showPaise = false, signed = true), pnlColor(o.net))
                ValueRow("Data check", "${(o.completeness * PERCENT).toInt()}% of 1-minute bars · ${s.rules.id}")
            }
            else -> Unit
        }
        Text(s.reason, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ScorecardCard(title: String, sc: Scorecard, costPaise: Long) {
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
    }
}

@Composable
private fun CostCard(costPaise: Long, onCost: (Long) -> Unit) {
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
private fun LedgerRow(x: ScoredSignal) {
    val o = x.outcome
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${x.signal.issuedAt.atZone(IST).format(DAY)} · ${x.signal.instrument.label}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        val net = (o as? Outcome.Closed)?.net
        Text(net?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: status(o),
            color = net?.let { pnlColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun status(o: Outcome) = when (o) {
    Outcome.Waiting -> "Waiting for entry"
    is Outcome.Live -> "Live"
    is Outcome.Closed -> o.reason.label
    Outcome.Expired -> "Expired"
    is Outcome.Invalidated -> "Invalidated"
    is Outcome.Unscored -> "Unscored"
    is Outcome.NotTaken -> "Not taken"
}

private fun rs(v: Double) = IndianFormat.price(Paise.ofRupees(v))
private fun pct(v: Double) = "${(v * PERCENT).toInt()}%"
private fun rr(reward: Long, risk: Long) = if (risk > 0) String.format(java.util.Locale.ROOT, "%.1fR", reward.toDouble() / risk) else "—"
