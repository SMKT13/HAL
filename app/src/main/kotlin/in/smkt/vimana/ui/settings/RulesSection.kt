package `in`.smkt.vimana.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.plan.CapDialog
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.plan.TargetDialog
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.portfolio.SizingDialog
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy")

/**
 * "Your rules" (1.12.0): the numbers your plan uses, in one place. Each one can still be changed where it is shown
 * (cap and target on Today, capital and risk on Position, Size a new trade); these are the same settings, not copies.
 */
@Composable
internal fun RulesSection(s: AppSettings, vm: SettingsViewModel, plan: PlanViewModel, portfolio: PortfolioViewModel) {
    var cap by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf(false) }
    var sizing by rememberSaveable { mutableStateOf(false) }
    val border = LocalVimanaColors.current.cardBorder
    SectionCard("Your rules") {
        ValueRow("Monthly loss cap", s.monthlyLossCapPaise?.let { IndianFormat.rupees(Paise(it), showPaise = false) } ?: "Off")
        CardAction(onClick = { cap = true }) { Text(if (s.monthlyLossCapPaise == null) "Set a monthly loss cap" else "Change cap") }
        ValueRow("Recovery target month", s.recoveryTargetEpochDay?.let { LocalDate.ofEpochDay(it).format(MONTH) } ?: "Not set")
        CardAction(onClick = { target = true }) { Text(if (s.recoveryTargetEpochDay == null) "Set a target month" else "Change target month") }
        HorizontalDivider(color = border)
        ValueRow("Trading capital", s.tradingCapitalPaise?.let { IndianFormat.rupees(Paise(it), showPaise = false) } ?: "Not set")
        // Same form as the sizing dialog and card ("1%", "1.5%"), whatever the phone's language.
        ValueRow("Risk per trade", `in`.smkt.vimana.ui.portfolio.pct(s.riskPerTradeBps / 100.0) + "%")
        CardAction(onClick = { sizing = true }) { Text("Change capital or risk") }
        HorizontalDivider(color = border)
        Text("Cost method for realised P&L", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(s.costMethod == CostMethod.FIFO, { vm.setCostMethod(CostMethod.FIFO) }, label = { Text("FIFO") })
            FilterChip(s.costMethod == CostMethod.WEIGHTED_AVERAGE, { vm.setCostMethod(CostMethod.WEIGHTED_AVERAGE) }, label = { Text("Weighted average") })
        }
        Text("Changing the method recalculates reports; stored transactions are never modified.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (cap) CapDialog(s.monthlyLossCapPaise?.let(::Paise), onDismiss = { cap = false }) { plan.setMonthlyLossCap(it?.value); cap = false }
    if (target) TargetDialog(s.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay), onDismiss = { target = false }) {
        plan.setRecoveryTarget(it); target = false
    }
    if (sizing) SizingDialog(s.tradingCapitalPaise?.let(::Paise), s.riskPerTradeBps, onDismiss = { sizing = false }) { c, b ->
        portfolio.setSizing(c, b); sizing = false
    }
}
