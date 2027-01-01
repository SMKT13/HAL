package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketClock
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.GuardStatus
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.planning.RecoveryGap
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.RollingText
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.fillIn
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.signals.status
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** HAL and Nifty on one line, with the market's state and the prices' day under it. Tapping opens Market. */
@Composable
internal fun PriceLine(m: TodayMarket, session: MarketClock.Session, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val day = m.spot?.let {
        MarketCalendar.dayWord(MarketCalendar.sessionOf(Instant.ofEpochMilli(it.asOfMillis).atZone(IST), m.holidays), LocalDate.now(IST))
    }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) {}.heightIn(min = 48.dp).padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        LabelValue(label = { Text(priceText("HAL", m.spot), maxLines = 1) }, value = { Text(priceText("Nifty", m.benchmark), maxLines = 1) },
            modifier = Modifier.fillMaxWidth())
        val from = day?.let { " · prices from ${it.removePrefix("on ")}" }.orEmpty()
        Text("Market: ${session.label.lowercase()}$from", style = MaterialTheme.typography.labelMedium, color = muted)
    }
}

@Composable
private fun priceText(name: String, q: QuoteEntity?): AnnotatedString {
    val small = MaterialTheme.typography.labelLarge.toSpanStyle()
    val muted = small.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val mono = small.merge(NumberStyle.toSpanStyle())
    val pct = q?.previousClosePaise?.takeIf { it != 0L }?.let { (q.lastPaise - it) * PERCENT / it }
    val tone = signColor(pct)
    return buildAnnotatedString {
        withStyle(muted) { append(name + " " + if (q == null) "no price yet" else "") }
        if (q != null) withStyle(mono.copy(fontWeight = FontWeight.SemiBold)) { append(IndianFormat.price(Paise(q.lastPaise))) }
        if (pct != null) withStyle(mono.copy(color = tone)) { append(" " + IndianFormat.percent(pct)) }
    }
}

/** The loss still to recover, how much is back, and the pace it needs. Tapping opens the full figures. */
@Composable
internal fun RecoveryGlance(r: PlanningReport, p: PortfolioState?, target: LocalDate?, onOpen: () -> Unit) {
    val recovery = p?.lossRecovery
    val colors = LocalVimanaColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val g = r.gap
    VimanaCard(onClick = onOpen) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r.guard.status == GuardStatus.HIT) Pill("Stop trading this month: your loss cap is reached", colors.loss, colors.loss.copy(alpha = HIT_ALPHA))
            Text("Still to recover", style = MaterialTheme.typography.labelMedium, color = muted)
            RollingText(g.remainingRealised.value, rs(g.remainingRealised), MaterialTheme.typography.headlineLarge.merge(NumberStyle),
                fontWeight = FontWeight.Bold,
                color = if (g.remainingRealised.value > 0) MaterialTheme.colorScheme.onSurface else colors.gain)
            p?.let(::openMtmText)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = muted) }
            val start = recovery?.startingLoss?.takeIf { it.value > 0 }
            if (start == null && !g.goalReached) {
                Text("Set your lifetime loss to track it back to zero ›", style = MaterialTheme.typography.labelLarge, color = colors.info)
                return@Column
            }
            val shown by fillIn((if (g.goalReached) 1.0 else recovery?.progress ?: 0.0).coerceIn(0.0, 1.0).toFloat())
            Meter(shown, colors.gain)
            if (start != null) LabelValue(
                label = { Text(backOf(recovery.recoveredSoFar, start), style = MaterialTheme.typography.labelMedium, color = muted) },
                value = { Text(target?.let { "Goal ${it.format(MONTH_YEAR)}" }.orEmpty(), style = MaterialTheme.typography.labelMedium, color = muted) },
                modifier = Modifier.fillMaxWidth(),
            )
            PaceLine(g)
        }
    }
}

/** What is left once open trades count too; null with nothing open or nothing to recover. Without every price it says so instead of guessing. */
internal fun openMtmText(p: PortfolioState): String? = when {
    p.summary.valuations.isEmpty() -> null
    // Nothing to recover either way: the line would only repeat the zero above it.
    p.lossRecovery.remainingRealised.value == 0L && p.lossRecovery.remainingIncludingOpen?.value == 0L -> null
    else -> openMtmText(p.lossRecovery.remainingIncludingOpen)
}

internal fun openMtmText(left: Paise?): String = when {
    left == null -> "Open MTM not counted: a price is missing"
    left.value == 0L -> "Nothing left with open MTM"
    else -> "${rs(left)} with open MTM"
}

/** "₹25,260 back of ₹1,85,000", or how much deeper it is when results since the start are negative. */
@Composable
private fun backOf(back: Paise, start: Paise): AnnotatedString {
    val tone = signColor(back.value.toDouble())
    val mono = NumberStyle.toSpanStyle()
    return buildAnnotatedString {
        withStyle(mono.copy(color = tone)) { append(rs(Paise(kotlin.math.abs(back.value)))) }
        append(if (back.value < 0) " lost since, on top of " else " back of ")
        withStyle(mono) { append(rs(start)) }
    }
}

@Composable
private fun PaceLine(g: RecoveryGap) {
    val colors = LocalVimanaColors.current
    val needed = g.neededPerMonth?.takeIf { !g.goalReached && it.value > 0 } ?: return
    Text(
        buildAnnotatedString {
            append(when (g.onPace) { true -> "On pace. It needs "; false -> "Behind pace. It needs "; null -> "It needs " })
            withStyle(NumberStyle.toSpanStyle()) { append(rs(needed)) }
            append(" a month.")
        },
        style = MaterialTheme.typography.labelMedium,
        color = when (g.onPace) { true -> colors.gain; false -> colors.warning; null -> MaterialTheme.colorScheme.onSurfaceVariant },
    )
}

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)
private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
private const val PERCENT = 100.0
private const val HIT_ALPHA = 0.12f
