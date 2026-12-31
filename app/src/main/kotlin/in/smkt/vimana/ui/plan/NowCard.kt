package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.risk.HedgeAnalysis
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.common.LinkRow
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.portfolio.ruleReason
import `in`.smkt.vimana.ui.portfolio.trendColor
import `in`.smkt.vimana.ui.portfolio.trendTag
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Where the rows of [NowCard] lead. */
internal class NowNav(val onExit: () -> Unit, val onCover: () -> Unit, val onTrend: () -> Unit)

/** Your whole HAL result today, then the three things your rules turn on: the exit, the puts and the trend. */
@Composable
internal fun NowCard(r: PlanningReport, p: PortfolioState?, levels: ClosingLevels?, trend: TrendSignal?, phoneAlerts: Boolean, nav: NowNav) {
    val colors = LocalVimanaColors.current
    VimanaCard {
        Total(r, p)
        HorizontalDivider(color = colors.cardBorder)
        val exit = exitText(levels, r.closing, phoneAlerts)
        LinkRow(Link("Your exit", exit.detail, exit.value, when (exit.tone) {
            ExitTone.OUT -> colors.loss
            ExitTone.NEAR -> colors.warning
            ExitTone.PLAIN -> null
        }, onClick = nav.onExit))
        p?.let { coverText(it) }?.let { c ->
            HorizontalDivider(color = colors.cardBorder)
            LinkRow(Link("Cover", c.detail, c.value, if (c.full) colors.gain else colors.warning, onClick = nav.onCover))
        }
        trend?.let {
            HorizontalDivider(color = colors.cardBorder)
            LinkRow(Link("Trend rule", ruleReason(it), trendTag(it), trendColor(it), onClick = nav.onTrend))
        }
    }
}

@Composable
private fun Total(r: PlanningReport, p: PortfolioState?) {
    val colors = LocalVimanaColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val booked = p?.summary?.lifetimeRealised
    val net = p?.lossRecovery?.lifetimeNet
    Column(Modifier.padding(16.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (r.gap.goalReached) Pill("Goal reached: lifetime loss is zero", colors.gain, colors.gainSoft)
        Text("Where you are today", style = MaterialTheme.typography.labelMedium, color = muted)
        val shown = net ?: booked ?: return@Column
        Text(signed(shown), style = MaterialTheme.typography.headlineLarge.merge(NumberStyle), fontWeight = FontWeight.Bold,
            color = if (shown.value > 0) colors.gain else MaterialTheme.colorScheme.onSurface)
        Text(when {
            net == null -> "Booked only: an open position has no price yet."
            booked == null || net == booked -> "All booked."
            else -> "Booked ${signed(booked)} and open ${signed(net - booked)}"
        }, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

/** The owner's rules in their own words, one line each, or a prompt to write them. */
@Composable
internal fun RulesCard(rules: String?, onEdit: () -> Unit) {
    SectionCard("Your rules") {
        val lines = rules?.lines()?.filter { it.isNotBlank() }.orEmpty()
        if (lines.isEmpty()) {
            Text("Write your trading rules here, one per line, so they are in front of you when you decide.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        lines.forEach { Text(it.trim(), style = MaterialTheme.typography.bodyMedium) }
        CardAction(onClick = onEdit) { Text(if (lines.isEmpty()) "Write your rules" else "Edit your rules") }
    }
}

internal enum class ExitTone { PLAIN, NEAR, OUT }

internal data class ExitText(val detail: String, val value: String?, val tone: ExitTone)

/** The exit row in words. [s] is null without a long position. */
internal fun exitText(l: ClosingLevels?, s: ClosingStatus?, phoneAlerts: Boolean): ExitText {
    val set = l?.exitBelow
    return when {
        set == null -> ExitText("Choose the closing price to get out at, and Vimana tells you when a day ends below it.", "Set", ExitTone.PLAIN)
        s == null -> ExitText("Close below ${level(set)}. It counts while you hold HAL futures or shares.", null, ExitTone.PLAIN)
        s.exitOn != null && s.exitClose != null -> ExitText(
            "HAL closed at ${level(s.exitClose!!)} on ${day(s.exitOn!!)}, below your ${level(s.exitLevel)}. Your rule says close the position.",
            "Exit", ExitTone.OUT)
        else -> insideText(l, s, phoneAlerts)
    }
}

private fun insideText(l: ClosingLevels, s: ClosingStatus, phoneAlerts: Boolean): ExitText {
    val away = s.away
    val detail = listOfNotNull(
        "Close below ${level(s.exitLevel)}." + (s.close?.let { " HAL closed at ${level(it)} on ${day(s.asOf!!)}." } ?: " No closing price stored yet."),
        s.stepUpAbove?.let { up -> "Moves to ${level(l.exitAfterStepUp!!)} after a close above ${level(up)}." },
        s.stepUpOn?.let { "Moved up after the close on ${day(it)}." },
        if (s.setBeforePosition) "Set before you opened this position: check it and save again." else null,
        if (phoneAlerts) null else "Phone alerts are off in Settings.",
    ).joinToString(" ")
    val near = away != null && away.value < s.exitLevel.value * NEAR_SHARE
    return ExitText(detail, away?.let { "${level(it)} away" }, if (near) ExitTone.NEAR else ExitTone.PLAIN)
}

internal data class CoverText(val detail: String, val value: String, val full: Boolean)

/** How many of the futures lots have a put, and until when; null without a long futures position. */
internal fun coverText(p: PortfolioState): CoverText? {
    val lot = p.legs.map { it.position.instrument }
        .firstOrNull { it.underlying == MarketKeys.UNDERLYING && it.type == InstrumentType.FUTURE && it.expiry?.isBefore(p.today) == false }?.lotSize
    return p.hedge?.let { coverText(it, lot) }
}

internal fun coverText(h: HedgeAnalysis, lot: Int?): CoverText? {
    if (h.exposureQty <= 0 || lot == null || lot <= 0) return null
    fun lots(q: Int) = if (q % lot == 0) "${q / lot}" else "%.1f".format(Locale.ROOT, q.toDouble() / lot)
    val value = "${lots(h.hedgedQty)} of ${lots(h.exposureQty)} " + if (h.exposureQty == lot) "lot" else "lots"
    val gap = h.gap
    return CoverText(when {
        h.hedgedQty == 0 -> "No puts under your futures."
        gap != null -> "Puts until ${day(gap.hedgeEnds)}."
        else -> "Puts last as long as your futures."
    }, value, h.unhedgedQty == 0)
}

/** A HAL level: "1,000", with paise only when it has any. */
internal fun level(p: Paise): String = if (p.value % PAISE == 0L) IndianFormat.group(p.value / PAISE) else IndianFormat.price(p)

private fun signed(p: Paise) = IndianFormat.rupees(p, showPaise = false, signed = true)
private fun day(d: LocalDate): String = d.format(DAY)
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private const val PAISE = 100L
private const val NEAR_SHARE = 0.03
