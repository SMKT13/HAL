package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.RiskSize
import `in`.smkt.vimana.data.settings.MAX_RISK_BPS
import java.util.Locale
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.core.strategy.TrendSignal.Action
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle

/**
 * "Exit and re-entry": what the 20/50-day trend rule says about the open HAL book today. Analysis only; it never
 * places or closes anything, and it uses daily closes, so it changes at most once a day.
 */
@Composable
internal fun TrendCard(
    s: TrendSignal?, netDelta: Double?, partial: Boolean,
    sizing: Sizing = Sizing(null, RiskSize.DEFAULT_RISK_PCT, null), onEditSizing: () -> Unit = {},
    /** False on Positions since 1.12.0: sizing is in Risk, "Size a trade". */
    showSizing: Boolean = true,
) {
    if (s == null) return
    val colors = LocalVimanaColors.current
    val tone: Color = when (s.action) {
        Action.HOLD, Action.RE_ENTER -> colors.gain
        Action.EXIT -> colors.loss
        Action.WAIT -> colors.warning
    }
    SectionCard("Exit and re-entry", trailing = s.exposure.label) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(TrendView.headline(s), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = tone,
                modifier = Modifier.semantics { heading() })
            Text("Close ${TrendView.price(s.close)} on ${TrendView.date(s)}", style = MaterialTheme.typography.bodyMedium.merge(NumberStyle))
            Text(TrendView.reason(s), style = MaterialTheme.typography.bodyMedium)
            Text(TrendView.next(s), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        TrendView.warning(s, netDelta)?.let {
            HorizontalDivider(color = colors.cardBorder)
            Text(it, style = MaterialTheme.typography.bodyMedium,
                color = if (s.belowWarning) colors.warning else MaterialTheme.colorScheme.onSurface)
        }
        if (showSizing) {
            HorizontalDivider(color = colors.cardBorder)
            TrendSizing(s, sizing, onEditSizing)
        } else {
            Note("Position size for this rule: Risk, Size a trade.")
        }
        s.history?.let { Note(TrendView.history(it)) }
        if (partial) Note("An option leg has no delta yet (no IV in the chain), so only futures and shares set the direction.")
        Note("Rule: long while HAL's 20-day EMA is above its 50-day EMA, on daily closes. " +
            "It was the steadiest of 7 rules tested on HAL 2019-2026. Analysis only, not advice.")
    }
}

/** Shares and lots that keep a fall to the warning line within the risk you set, and the button to set capital or risk. */
@Composable
internal fun TrendSizing(s: TrendSignal, sizing: Sizing, onEditSizing: () -> Unit) {
    val r = sizing.capital?.let { RiskSize.of(s, it, sizing.riskPct, sizing.lotSize) }
    val sizeText = TrendView.size(s, r, sizing.capital != null)
    if (sizeText != null) Text(sizeText, style = MaterialTheme.typography.bodyMedium)
    TextButton(onClick = onEditSizing, contentPadding = PaddingValues(0.dp)) {
        Text(if (sizing.capital == null) "Set your capital to size a trade" else "Change capital or risk")
    }
}

/** Capital in rupees (null = not set), risk % per trade and the HAL lot size, for the sizing line. */
internal data class Sizing(val capital: Double?, val riskPct: Double, val lotSize: Int?)

/** Capital and risk % for the sizing line. Saved on the phone and in backups; nothing else uses them. */
@Composable
internal fun SizingDialog(capital: Paise?, riskBps: Int, onDismiss: () -> Unit, onSave: (Paise?, Int) -> Unit) {
    var cap by rememberSaveable { mutableStateOf(capital?.let { (it.value / 100).toString() } ?: "") }
    var risk by rememberSaveable { mutableStateOf(String.format(Locale.ROOT, "%.2f", riskBps / 100.0).trimEnd('0').trimEnd('.')) }
    val capP = runCatching { Paise.of(cap.trim()) }.getOrNull()?.takeIf { it.value > 0 }
    val bps = risk.trim().toDoubleOrNull()?.let { Math.round(it * 100).toInt() }?.takeIf { it in 1..MAX_RISK_BPS }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Position size") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The card works out how many shares or lots keep a fall to the warning line within this share of your capital.")
                Num("Trading capital ₹", cap, Modifier.fillMaxWidth()) { cap = it }
                Num("Risk per trade %", risk, Modifier.fillMaxWidth()) { risk = it }
                if (capP == null) Text("Enter your trading capital in rupees to save.", color = MaterialTheme.colorScheme.error)
                if (bps == null) Text("Risk must be between 0.01% and 5%.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { Button(onClick = { onSave(capP, bps!!) }, enabled = capP != null && bps != null) { Text("Save") } },
        dismissButton = {
            Row {
                if (capital != null) TextButton(onClick = { onSave(null, bps ?: riskBps) }) { Text("Clear") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
