package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.PlanningEngine
import `in`.smkt.vimana.core.planning.StopRisk
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)

/**
 * "Size a trade" on Portfolio, Risk (1.12.0): the trend rule's position size for your capital and risk (was on the Exit and
 * re-entry card) and the loss-at-stop check for a futures trade with an optional put hedge (was "Size check" on Today).
 * Same calculations as before; only where they are shown changed.
 */
@Composable
internal fun SizeTradeCard(trend: TrendSignal?, sizing: Sizing, onEditSizing: () -> Unit, liveLot: Int?) {
    SectionCard(SIZE_TITLE) {
        if (trend != null) {
            Text("For the trend rule", style = MaterialTheme.typography.titleSmall)
            TrendSizing(trend, sizing, onEditSizing)
            HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
        }
        Text("Loss at your stop", style = MaterialTheme.typography.titleSmall)
        StopCheck(liveLot)
    }
}

internal const val SIZE_TITLE = "Size a trade"

@Composable
private fun StopCheck(liveLot: Int?) {
    var entry by rememberSaveable { mutableStateOf("") }
    var stop by rememberSaveable { mutableStateOf("") }
    var lots by rememberSaveable { mutableStateOf("1") }
    var lotSize by rememberSaveable { mutableStateOf("") }
    // Filled from Upstox once known, unless you have typed your own value.
    LaunchedEffect(liveLot) { if (lotSize.isBlank() && liveLot != null) lotSize = liveLot.toString() }
    var premium by rememberSaveable { mutableStateOf("") }
    var hedgeQty by rememberSaveable { mutableStateOf("") }
    var long by rememberSaveable { mutableStateOf(true) }
    val colors = LocalVimanaColors.current

    Text("Loss if the stop is hit, for a futures trade with an optional put hedge.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(true to "Long", false to "Short").forEachIndexed { i, (v, label) ->
            SegmentedButton(selected = long == v, onClick = { long = v }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(label) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Num("Entry ₹", entry, Modifier.weight(1f)) { entry = it }
        Num("Stop ₹", stop, Modifier.weight(1f)) { stop = it }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Num("Lots", lots, Modifier.weight(1f), decimal = false) { lots = it }
        Num("Lot size", lotSize, Modifier.weight(1f), decimal = false) { lotSize = it }
    }
    Text(
        when {
            liveLot == null -> "Lot size not loaded yet. Refresh on Market, or type it."
            lotSize == liveLot.toString() -> "Lot size $liveLot, from Upstox."
            else -> "Upstox lot size is $liveLot; you entered your own."
        },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Num("Put premium ₹", premium, Modifier.weight(1f)) { premium = it }
        Num("Put qty", hedgeQty, Modifier.weight(1f), decimal = false) { hedgeQty = it }
    }
    val risk = sizeCheck(SizeInputs(entry, stop, lots, lotSize, premium, hedgeQty, long))
    if (risk != null) {
        if (!risk.stopValid) {
            Text("The stop must be ${if (long) "below" else "above"} the entry for a ${if (long) "long" else "short"} trade.", color = colors.loss)
        } else {
            ValueRow("Loss per lot at stop", rs(risk.perLot), colors.loss)
            ValueRow("Futures loss at stop", rs(risk.futuresLoss), colors.loss)
            if (risk.hedgePremium.value > 0) ValueRow("Put premium paid", rs(risk.hedgePremium))
            ValueRow("Worst case if stopped out", rs(risk.worstCase), colors.loss)
            Text("Futures margin is blocked, not spent. Charges are not included.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class SizeInputs(
    val entry: String, val stop: String, val lots: String, val lotSize: String,
    val premium: String, val hedgeQty: String, val long: Boolean,
)

/** Null until every field parses; blank hedge fields mean no hedge. */
private fun sizeCheck(i: SizeInputs): StopRisk? {
    fun money(t: String) = runCatching { Paise.of(t) }.getOrNull()?.takeIf { it.value > 0 }
    val e = money(i.entry)
    val s = money(i.stop)
    val n = i.lots.toIntOrNull()?.takeIf { it > 0 }
    val ls = i.lotSize.toIntOrNull()?.takeIf { it > 0 }
    val pr = if (i.premium.isBlank()) Paise.ZERO else money(i.premium)
    val hq = if (i.hedgeQty.isBlank()) 0 else i.hedgeQty.toIntOrNull()?.takeIf { it >= 0 }
    val ready = listOf(e, s, n, ls, pr, hq).all { it != null }
    return if (!ready) null else PlanningEngine.lossAtStop(e!!, s!!, if (i.long) Direction.LONG else Direction.SHORT, ls!!, n!!, pr!!, hq!!)
}

@Composable
internal fun Num(label: String, value: String, modifier: Modifier, decimal: Boolean = true, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
