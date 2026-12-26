package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.journal.TradeTag
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.MonthGuard
import `in`.smkt.vimana.core.portfolio.RealisedRow
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.common.EmptyState
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRows
import `in`.smkt.vimana.ui.common.LoadingSkeleton
import `in`.smkt.vimana.ui.common.SectionHeader
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.pnlColor
import `in`.smkt.vimana.ui.plan.CapBar
import `in`.smkt.vimana.ui.plan.CapDialog
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Journal tab: what has been recovered, month by month, the cap, and the latest closed trades. */
@Composable
fun JournalScreen(factory: ViewModelProvider.Factory, onOpenPage: (JournalPage) -> Unit = {}, onOpenPlans: () -> Unit = {}) {
    val vm: PortfolioViewModel = viewModel(factory = factory)
    val planVm: PlanViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val report by planVm.report.collectAsStateWithLifecycle()
    val settings by planVm.settings.collectAsStateWithLifecycle()
    var editCap by rememberSaveable { mutableStateOf(false) }
    val p = (state as? Loadable.Ready)?.value
    val r = (report as? Loadable.Ready)?.value
    if (p == null || r == null) { LoadingSkeleton(); return }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { RecoveredHeader(p) }
        item { MonthsCard(p.lossRecovery, r.gap.neededPerMonth) { onOpenPage(JournalPage.DAYS) } }
        item { SectionHeader("This month against your cap") }
        item { CapCard(r.guard) { editCap = true } }
        item { SectionHeader("Closed trades") }
        item { ClosedTrades(p.realised, tags, vm::setTag) }
        item { LinkRows(journalLinks(p.realised.size, onOpenPage, onOpenPlans)) }
    }
    if (editCap) CapDialog(settings.monthlyLossCapPaise?.let(::Paise), onDismiss = { editCap = false }) { planVm.setMonthlyLossCap(it?.value); editCap = false }
}

internal fun journalLinks(closed: Int, onOpenPage: (JournalPage) -> Unit, onOpenPlans: () -> Unit): List<Link> = listOf(
    Link(JournalPage.YEARS.title, "Futures, options and charges for each financial year") { onOpenPage(JournalPage.YEARS) },
    Link(JournalPage.COST.title, "Mistakes you tagged, by rupees lost") { onOpenPage(JournalPage.COST) },
    Link(JournalPage.OPEN_PNL.title, "The daily move of your open position") { onOpenPage(JournalPage.OPEN_PNL) },
    Link("Trade plans", "How well you kept to stops and targets", onClick = onOpenPlans),
    Link(JournalPage.TRADES.title, "Edit, void, add old P&L or export", if (closed > 0) "$closed closed" else null) { onOpenPage(JournalPage.TRADES) },
)

/** Recovered since the start date and what is left; before a lifetime loss is set, the booked total. */
@Composable
private fun RecoveredHeader(p: PortfolioState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val lr = p.lossRecovery
    val tracking = lr != null && lr.startingLoss.value > 0
    val shown = if (tracking) lr.recoveredSoFar else p.summary.lifetimeRealised
    Column(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val since = lr?.startDate?.takeIf { tracking }?.format(SINCE)
        Text(if (since == null) "Booked so far" else "Booked since $since", style = MaterialTheme.typography.labelMedium, color = muted)
        Text(IndianFormat.rupees(shown, showPaise = false, signed = true), style = MaterialTheme.typography.headlineMedium.merge(NumberStyle),
            fontWeight = FontWeight.SemiBold, color = pnlColor(shown))
        if (lr != null && tracking) Text(
            if (lr.remainingRealised.value == 0L) "Lifetime loss recovered" else "${rs(lr.remainingRealised)} still to recover",
            style = MaterialTheme.typography.labelLarge, color = muted,
        )
    }
}

@Composable
private fun CapCard(guard: MonthGuard, onEdit: () -> Unit) {
    if (guard.cap == null) {
        LinkRows(listOf(Link("No monthly loss cap", "Set one and Today tells you when to stop for the month", "Set",
            LocalVimanaColors.current.info, onClick = onEdit)))
    } else VimanaCard(onClick = onEdit) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { CapBar(guard) }
    }
}

/** The latest closed trades; tapping one shows its tags. All of them are on the day calendar. */
@Composable
private fun ClosedTrades(rows: List<RealisedRow>, tags: Map<Long, Set<TradeTag>>, onTag: (Long, TradeTag, Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    VimanaCard {
        if (rows.isEmpty()) EmptyState("No closed trades yet", "When you close a position its result appears here, after charges.")
        rows.take(LATEST).forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
            val on = tags[r.closeTxnId].orEmpty()
            val isOpen = open == r.closeTxnId && r.closeTxnId != 0L
            ClosedRow(r, on, isOpen) { open = if (isOpen) null else r.closeTxnId }
            ExpandArea(isOpen) { Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) { TagRow(r.closeTxnId, on, onTag) } }
        }
    }
}

@Composable
private fun ClosedRow(r: RealisedRow, tags: Set<TradeTag>, isOpen: Boolean, onToggle: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val note = when {
        tags.isNotEmpty() -> tags.joinToString { it.label }
        r.closeTxnId == 0L -> r.kind.label
        r.net.value < 0 -> "What went wrong? Add a tag"
        else -> "Add a tag"
    }
    Row(
        Modifier.fillMaxWidth().expandToggle(isOpen, onToggle).semantics(mergeDescendants = true) {}
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(r.instrumentLabel, style = MaterialTheme.typography.titleSmall)
            Text("${r.date.format(CLOSED)} · $note", style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(IndianFormat.rupees(r.net, showPaise = false, signed = true), style = MaterialTheme.typography.titleSmall.merge(NumberStyle),
                color = pnlColor(r.net))
            Text("${r.qty} qty", style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

private val SINCE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val CLOSED = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private const val LATEST = 3
