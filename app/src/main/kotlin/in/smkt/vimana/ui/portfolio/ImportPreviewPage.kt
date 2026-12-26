package `in`.smkt.vimana.ui.portfolio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.ContractTrades
import `in`.smkt.vimana.core.portfolio.ImportPlan
import `in`.smkt.vimana.core.portfolio.LossImpact
import `in`.smkt.vimana.core.portfolio.Overlap
import `in`.smkt.vimana.core.portfolio.OverlapChoice
import `in`.smkt.vimana.data.ImportPreview
import `in`.smkt.vimana.ui.common.MoneyRow
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.SectionHeader
import `in`.smkt.vimana.ui.common.ValueRow
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * What a chosen CSV file would add, before anything is saved: the booked result, contracts already in Vimana, and whether the
 * lifetime loss already covers these trades. [saving] while the import is being written. [onImport] gets the answer about the
 * lifetime loss, or null when the question does not come up.
 */
@Composable
internal fun ImportPreviewPage(
    p: ImportPreview, saving: Boolean, onChoose: (String, OverlapChoice) -> Unit, onCancel: () -> Unit, onImport: (Boolean?) -> Unit,
) {
    // Never answered for the owner: the wrong answer would count a loss twice, or lose one.
    var included by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val plan = p.plan
    BackHandler(onBack = { if (!saving) onCancel() })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SummaryCard(plan) }
        if (plan.errors.isNotEmpty()) item { ErrorsCard(plan) }
        if (plan.overlaps.isNotEmpty()) {
            item { SectionHeader("Already in Vimana") }
            item { Note("You have trades on these contracts too. Keep yours if they are the same trades, so nothing counts twice.") }
            items(plan.overlaps, key = { it.key }) { o -> OverlapCard(o) { onChoose(o.key, it) } }
        }
        plan.loss?.let { l -> item { LossCard(l, plan, included) { included = it } } }
        if (plan.otherEntries > 0) item {
            Note("You also typed in ${plural(plan.otherEntries, "other P&L entry", "other P&L entries")}. If they cover these trades, remove them " +
                "after importing, or they count twice.")
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Note("Make a backup first: Settings, then Backup.")
                Buttons(plan, saving, ready = plan.rows.isNotEmpty() && (plan.loss == null || included != null), onCancel) {
                    onImport(included.takeIf { plan.loss != null })
                }
                if (plan.loss != null && included == null) Note("Answer the question about your lifetime loss to import.")
            }
        }
    }
}

@Composable
private fun Buttons(plan: ImportPlan, saving: Boolean, ready: Boolean, onCancel: () -> Unit, onImport: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onCancel, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !saving, shape = MaterialTheme.shapes.medium) { Text("Cancel") }
        Button(onImport, Modifier.weight(1f).heightIn(min = 48.dp), enabled = ready && !saving, shape = MaterialTheme.shapes.medium) {
            Text(if (saving) "Importing…" else "Import ${plan.rows.size}")
        }
    }
}

@Composable
private fun SummaryCard(plan: ImportPlan) {
    val e = plan.effect
    SectionCard("Check before importing", trailing = "Nothing saved yet") {
        if (plan.rows.isEmpty()) Text("There is nothing new to add from this file.", style = MaterialTheme.typography.bodyMedium)
        else {
            ValueRow("Buys and sells to add", "${plan.rows.size}")
            ValueRow("Dates", "${e.firstDate?.format(DAY)} to ${e.lastDate?.format(DAY)}")
            ValueRow("Closed trades", "${e.closedTrades}")
            MoneyRow("Result before charges", e.gross)
            MoneyRow("Charges", e.charges, signed = false)
            MoneyRow("Result after charges", e.net)
            e.stillOpen.forEach { (label, qty) -> ValueRow("Still open after", "$label, ${abs(qty)} ${if (qty > 0) "bought" else "sold"}") }
        }
        if (plan.alreadyImported > 0) Note("${plural(plan.alreadyImported, "row was", "rows were")} imported before and will be skipped.")
        if (plan.removedEarlier > 0) {
            Note("${plural(plan.removedEarlier, "row matches a trade", "rows match trades")} you removed or corrected, and will be skipped.")
        }
        if (plan.leftOut > 0) Note("${plural(plan.leftOut, "row is", "rows are")} left out because you keep your own trades.")
        if (plan.replacedIds.isNotEmpty()) Note("${plural(plan.replacedIds.size, "trade", "trades")} of yours will be replaced. Undo puts them back.")
    }
}

@Composable
private fun ErrorsCard(plan: ImportPlan) = SectionCard("Rows that can't be read", trailing = "${plan.errors.size}") {
    plan.errors.take(MAX_ERRORS).forEach { Text("Line ${it.line}: ${it.messages.joinToString()}", style = MaterialTheme.typography.bodySmall) }
    if (plan.errors.size > MAX_ERRORS) Note("And ${plan.errors.size - MAX_ERRORS} more.")
    Note("These rows won't be imported. If they matter, cancel and correct the file first.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverlapCard(o: Overlap, onChoose: (OverlapChoice) -> Unit) = SectionCard(o.label) {
    ValueRow("Yours", describe(o.mine))
    ValueRow("File", describe(o.file))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OverlapChoice.entries.forEach { c -> FilterChip(selected = c == o.choice, onClick = { onChoose(c) }, label = { Text(c.label) }) }
    }
    Note(when (o.choice) {
        OverlapChoice.KEEP_MINE -> "The file's trades on this contract are left out."
        OverlapChoice.USE_FILE -> "Your trades on this contract are replaced, along with any tags and trade plan on them."
        OverlapChoice.ADD_BOTH -> "The file's trades are added to yours. Choose this only if they are different trades."
    })
}

private fun describe(c: ContractTrades): String {
    val open = if (c.openQty == 0) "closed" else "${abs(c.openQty)} still open"
    return "${plural(c.count, "entry", "entries")}, $open, ${money(c.net)}"
}

@Composable
private fun LossCard(l: LossImpact, plan: ImportPlan, included: Boolean?, onAnswer: (Boolean) -> Unit) = SectionCard("Your lifetime loss") {
    val change = plan.effect.net
    Text("You entered a lifetime loss of ${rs(l.current)} up to ${l.startDate.format(DAY)}. Does it already include the trades in this file?",
        style = MaterialTheme.typography.bodyMedium)
    Answer("Yes, it includes them", yesText(l) + " Your total result so far becomes ${money(plan.effect.lifetimeAfter - l.change)}.",
        included == true) { onAnswer(true) }
    Answer("No, they come on top", "The figure stays, and these trades change your total result by ${money(change)}, to " +
        "${money(plan.effect.lifetimeAfter)}.", included == false) { onAnswer(false) }
    Note("Trades closed on or after ${l.startDate.format(DAY)} count towards your recovery either way.")
}

private fun yesText(l: LossImpact): String =
    if (l.ifIncluded.value >= 0) "The figure goes from ${rs(l.current)} to ${rs(l.ifIncluded)}, because the trades now carry the rest."
    else "These trades lost more than your figure, so the rest of your history is kept as a profit of ${rs(-l.ifIncluded)}."

@Composable
private fun Answer(title: String, body: String, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RadioButton(selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun money(p: Paise) = IndianFormat.rupees(p, showPaise = false, signed = true)
private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private const val MAX_ERRORS = 5
