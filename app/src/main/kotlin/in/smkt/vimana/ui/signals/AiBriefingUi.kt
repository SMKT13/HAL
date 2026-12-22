package `in`.smkt.vimana.ui.signals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.ai.AiBriefing
import `in`.smkt.vimana.core.ai.AiPlan
import `in`.smkt.vimana.core.ai.BriefingKind
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.ui.common.GradientButton
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import `in`.smkt.vimana.ui.common.ErrorText
import java.util.Locale

/** State and actions for the AI briefing card. */
internal class AiBriefingUi(
    val history: List<AiBriefingItem>,
    val busy: Boolean,
    val message: String?,
    val consent: Pair<BriefingKind, String>?,
    val onGenerate: (BriefingKind, String, ShareChoice) -> Unit,
    val onCancelConsent: () -> Unit,
    val onSend: (AiBriefingItem, Boolean) -> Unit,
)

private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm")
private val OPEN: LocalTime = LocalTime.of(9, 15)
private val CLOSE: LocalTime = LocalTime.of(15, 30)

/** The briefing that fits the time of day: before the open, during the session, or after the close. */
internal fun defaultKind(t: LocalTime): BriefingKind = when {
    t.isBefore(OPEN) -> BriefingKind.PRE_MARKET
    t.isBefore(CLOSE) -> BriefingKind.LIVE_CHECK
    else -> BriefingKind.POST_MARKET
}

@Composable
internal fun AiBriefingCard(ui: AiBriefingUi) {
    var kind by rememberSaveable { mutableStateOf(defaultKind(LocalTime.now(IST))) }
    var focus by rememberSaveable { mutableStateOf("") }
    SectionCard("AI briefing", trailing = "Gemini, optional") {
        Text(
            "Built only from data stored in the app. Your positions are sent only if you agree. Every reply is checked " +
                "(format, prices near the market, only your real positions); a reply that fails is discarded, never shown.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // "Post-market wrap" broke mid-word in a third of a 320dp screen; the tab says "Post-market", the button the full name.
        PillTabs(BriefingKind.entries, kind, { if (it == BriefingKind.POST_MARKET) "Post-market" else it.label }, { kind = it })
        OutlinedTextField(focus, { focus = it.take(FOCUS_MAX) }, Modifier.fillMaxWidth(), label = { Text("Focus question (optional)") }, singleLine = true)
        GradientButton(if (ui.busy) "Working…" else "Generate ${kind.label.lowercase()}", { if (!ui.busy) ui.onGenerate(kind, focus, ShareChoice.ASK) })
        ui.message?.let { ErrorText(it) }
        ui.history.firstOrNull()?.let { BriefingView(it, ui.onSend) }
        if (ui.history.size > 1) History(ui.history.drop(1), ui.onSend)
    }
    ui.consent?.let { (k, f) -> ConsentDialog({ ui.onGenerate(k, f, it) }, ui.onCancelConsent) }
}

@Composable
private fun ConsentDialog(onChoice: (ShareChoice) -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Share your positions with Gemini?") },
    text = {
        Text(
            "The briefing can audit your open legs if your positions and P&L are sent to Google Gemini for this one briefing. " +
                "Without them, the briefing covers only market data.",
        )
    },
    confirmButton = { TextButton({ onChoice(ShareChoice.SHARE_ONCE) }) { Text("Share once") } },
    dismissButton = {
        Row {
            TextButton(onDismiss) { Text("Cancel") }
            TextButton({ onChoice(ShareChoice.WITHOUT_PORTFOLIO) }) { Text("Without positions") }
        }
    },
)

@Composable
private fun History(items: List<AiBriefingItem>, onSend: (AiBriefingItem, Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    HorizontalDivider()
    Text("Earlier briefings", style = MaterialTheme.typography.titleSmall)
    items.forEach { item ->
        val expanded = open == item.row.id
        Text(
            "${STAMP.format(Instant.ofEpochMilli(item.row.createdAtMillis).atZone(IST))} · ${kindLabel(item)} · " +
                (item.briefing?.headline ?: "Could not be read"),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth()
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button) { open = if (expanded) null else item.row.id },
        )
        if (expanded) BriefingView(item, onSend)
    }
}

private fun kindLabel(item: AiBriefingItem) = runCatching { BriefingKind.valueOf(item.row.kind).label }.getOrDefault(item.row.kind)

@Composable
private fun BriefingView(item: AiBriefingItem, onSend: (AiBriefingItem, Boolean) -> Unit) {
    val b = item.briefing ?: return Text("This saved briefing could not be read.", style = MaterialTheme.typography.bodySmall)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider()
        Text(b.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("${b.kind.label} · Stance ${cap(b.stance.name)} · Conviction ${cap(b.conviction.name)}", style = MaterialTheme.typography.labelMedium)
        Text(b.summary, style = MaterialTheme.typography.bodyMedium)
        if (b.keyLevels.isNotEmpty()) {
            Text("Key levels", style = MaterialTheme.typography.titleSmall)
            b.keyLevels.forEach { ValueRow(it.label, IndianFormat.price(it.price)) }
        }
        if (b.legAudit.isNotEmpty()) {
            Text("Your legs", style = MaterialTheme.typography.titleSmall)
            b.legAudit.forEach { ValueRow(it.leg, cap(it.action.name)); Text(it.note, style = MaterialTheme.typography.bodySmall) }
        }
        Bullets("Risk flags", b.riskFlags)
        b.futuresPlan?.let { PlanBlock("Futures plan (1 lot, nearest monthly)", it, item.row.futuresSignalId != null) { onSend(item, false) } }
        b.optionsPlan?.let { PlanBlock(optionTitle(it), it, item.row.optionSignalId != null) { onSend(item, true) } }
        Bullets("Action plan", b.actionPlan)
        Footer(item, b)
    }
}

@Composable
private fun Bullets(title: String, lines: List<String>) {
    if (lines.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleSmall)
    lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
}

private fun optionTitle(p: AiPlan) =
    "Options plan: buy the ATM monthly ${if (p.side == Direction.LONG) "CE" else "PE"} (levels on the future)"

@Composable
private fun PlanBlock(title: String, p: AiPlan, sent: Boolean, onSend: () -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    ValueRow("Side", cap(p.side.name))
    ValueRow("Entry zone", "${IndianFormat.price(p.entryLow)} – ${IndianFormat.price(p.entryHigh)}")
    ValueRow("Stop", IndianFormat.price(p.stop))
    ValueRow("Target 1", IndianFormat.price(p.target1))
    ValueRow("Target 2", IndianFormat.price(p.target2))
    ValueRow("Reward : risk", "1 : ${"%.2f".format(Locale.ROOT, p.rewardRisk)}")
    Text(
        "Reward : risk = (Target 2 − worst entry) ÷ (worst entry − stop), worked out by the app. Invalidation: ${p.invalidation}",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(onSend, enabled = !sent) { Text(if (sent) "Sent to Trade Tracker" else "Send to Trade Tracker") }
}

@Composable
private fun Footer(item: AiBriefingItem, b: AiBriefing) {
    val at = STAMP.format(Instant.ofEpochMilli(item.row.createdAtMillis).atZone(IST))
    val shared = if (item.row.sharedPortfolio) "your positions were shared" else "your positions were not shared"
    val focus = item.row.focus?.let { " Question: \"$it\"." } ?: ""
    Text(
        "Gemini (${item.row.model}), $at; $shared.$focus Levels come from Gemini and were checked against the price then. " +
            "${b.kind.label} view only, not investment advice.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun cap(s: String) = s.lowercase().replaceFirstChar { it.uppercase() }

private const val FOCUS_MAX = 400
