package `in`.smkt.vimana.ui.settings

import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRows
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.plan.CapDialog
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.plan.TargetDialog
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.portfolio.SizingDialog
import `in`.smkt.vimana.ui.portfolio.pct
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

/**
 * "Your rules" (1.12.0): the numbers your plan uses, in one place. Each one can still be changed where it is shown
 * (cap and target on Recovery, capital and risk on Position, Size a new trade); these are the same settings, not copies.
 */
@Composable
internal fun RulesLinks(s: AppSettings, plan: PlanViewModel, portfolio: PortfolioViewModel, onCostMethod: () -> Unit) {
    var cap by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf(false) }
    var sizing by rememberSaveable { mutableStateOf(false) }
    // Same form as the sizing dialog and card ("1%", "1.5%"), whatever the phone's language.
    val risk = pct(s.riskPerTradeBps / 100.0) + "% risk per trade"
    LinkRows(listOf(
        Link("Monthly loss cap", "Stop trading for the month when it is reached",
            s.monthlyLossCapPaise?.let { IndianFormat.rupees(Paise(it), showPaise = false) } ?: "Off") { cap = true },
        Link("Recovery target month", "Sets the pace on Today",
            s.recoveryTargetEpochDay?.let { LocalDate.ofEpochDay(it).format(MONTH) } ?: "Not set") { target = true },
        Link("Trading capital", risk, s.tradingCapitalPaise?.let { IndianFormat.rupees(Paise(it), showPaise = false) } ?: "Not set") { sizing = true },
        Link("Cost method", "How realised P&L is matched", costName(s.costMethod), onClick = onCostMethod),
    ))
    if (cap) CapDialog(s.monthlyLossCapPaise?.let(::Paise), onDismiss = { cap = false }) { plan.setMonthlyLossCap(it?.value); cap = false }
    if (target) TargetDialog(s.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay), onDismiss = { target = false }) {
        plan.setRecoveryTarget(it); target = false
    }
    if (sizing) SizingDialog(s.tradingCapitalPaise?.let(::Paise), s.riskPerTradeBps, onDismiss = { sizing = false }) { c, b ->
        portfolio.setSizing(c, b); sizing = false
    }
}
