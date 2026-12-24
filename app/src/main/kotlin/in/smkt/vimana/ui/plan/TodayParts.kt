package `in`.smkt.vimana.ui.plan

import java.time.Instant
import `in`.smkt.vimana.core.market.MarketCalendar
import androidx.compose.runtime.getValue
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.core.planning.MonthGuard
import `in`.smkt.vimana.core.planning.GuardStatus
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import `in`.smkt.vimana.ui.common.RollingText
import `in`.smkt.vimana.ui.common.fillIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.SignalsState
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HM = DateTimeFormatter.ofPattern("HH:mm")

/** What Today shows about the paper idea: the latest stored check and, if issued today, the idea itself. */
data class TodayIdea(val status: String?, val issued: Boolean, val signal: ScoredSignal?) {
    companion object {
        fun from(s: SignalsState, today: LocalDate): TodayIdea {
            val todays = s.ledger.firstOrNull { it.signal.issuedAt.atZone(IST).toLocalDate() == today && !it.signal.isOption }
            val status = s.issueStatus?.let { "${it.text} Checked ${it.checkedAt.atZone(IST).format(HM)}." }
            return TodayIdea(status, s.issueStatus?.issued == true || todays != null, todays)
        }
    }
}

/**
 * Top of Today in the desk layout: what is still to recover in large figures, the share recovered as a bar, what would be
 * left if everything were closed now, the target pace and this month's loss cap as a bar.
 */
@Composable
internal fun RecoveryHero(r: PlanningReport, recovery: LossRecovery?, target: LocalDate? = null) {
    val colors = LocalVimanaColors.current
    val g = r.gap
    VimanaCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (r.guard.status == GuardStatus.HIT) {
                Pill("Stop trading this month: your loss cap is reached", colors.loss, colors.loss.copy(alpha = HIT_ALPHA))
            }
            if (g.goalReached) {
                Pill("Goal reached: lifetime loss is zero", colors.gain, colors.gainSoft)
            } else {
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Still to recover", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    RollingText(g.remainingRealised.value, rs(g.remainingRealised), MaterialTheme.typography.headlineLarge.merge(NumberStyle),
                        fontWeight = FontWeight.Bold,
                        color = if (g.remainingRealised.value > 0) MaterialTheme.colorScheme.onSurface else colors.gain)
                    recovery?.takeIf { it.startingLoss.value > 0 }?.let { StartLine(it) }
                }
            }
            val progress = if (g.goalReached) 1.0 else recovery?.progress
            progress?.let { RecoveredBar(it) }
            HeroRows(r, target)
            CapBar(r.guard)
        }
    }
}

/** "Starting loss ₹X · recovered so far +₹Y", with only the amounts in mono so the words wrap like text. */
@Composable
private fun StartLine(lr: LossRecovery) {
    val mono = NumberStyle.toSpanStyle()
    Text(
        buildAnnotatedString {
            append("Starting loss ")
            withStyle(mono) { append(rs(lr.startingLoss)) }
            append(" · recovered so far ")
            withStyle(mono.copy(color = signColor(lr.recoveredSoFar.value.toDouble()))) {
                append(IndianFormat.rupees(lr.recoveredSoFar, showPaise = false, signed = true))
            }
        },
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** "Recovered" and the share, over a bar that fills in when Today opens. */
@Composable
private fun RecoveredBar(progress: Double) {
    val label = "%.1f%%".format(Locale.ROOT, progress * PERCENT)
    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "$label recovered" }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recovered", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val shown by fillIn(progress.coerceIn(0.0, 1.0).toFloat())
        Meter(shown, LocalVimanaColors.current.gain)
    }
}

/** If everything were closed now, the target month and the pace needed, each on its own row. */
@Composable
private fun HeroRows(r: PlanningReport, target: LocalDate?) {
    val colors = LocalVimanaColors.current
    val g = r.gap
    if (g.goalReached) return
    HorizontalDivider(color = colors.cardBorder)
    val ifClosed = g.remainingIncludingOpen
    ValueRow(
        "If you closed everything now",
        ifClosed?.let { if (it.value <= 0) "Nothing left" else "${rs(it)} left" },
        ifClosed?.let { c ->
            when {
                c.value < g.remainingRealised.value -> colors.gain
                c.value > g.remainingRealised.value -> colors.loss
                else -> null
            }
        },
    )
    target?.let { ValueRow("Target month", it.format(MONTH_YEAR)) }
    g.neededPerMonth?.let { ValueRow("Needed per month", rs(it)) }
    g.onPace?.let {
        Text(if (it) "On pace for your target" else "Behind pace for your target", style = MaterialTheme.typography.labelMedium,
            color = if (it) colors.gain else colors.warning)
    }
}

/** This month's loss against the cap you set, as a bar; nothing when no cap is set. */
@Composable
private fun CapBar(guard: MonthGuard) {
    val cap = guard.cap ?: return
    val colors = LocalVimanaColors.current
    val lost = Paise(maxOf(0L, -guard.realisedThisMonth.value))
    val share = if (cap.value > 0) (lost.value.toDouble() / cap.value).coerceIn(0.0, 1.0) else 1.0
    val color = when (guard.status) {
        GuardStatus.HIT -> colors.loss
        GuardStatus.NEAR -> colors.warning
        else -> colors.warning.copy(alpha = CAP_ALPHA)
    }
    HorizontalDivider(color = colors.cardBorder)
    Column(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "Monthly loss cap: ${rs(lost)} lost of ${rs(cap)}" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LabelValue(
            label = { Text("Monthly loss cap", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            value = {
                Text(
                    buildAnnotatedString {
                        withStyle(NumberStyle.toSpanStyle()) { append(rs(lost)) }
                        append(" of ")
                        withStyle(NumberStyle.toSpanStyle()) { append(rs(cap)) }
                    },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Meter(share.toFloat(), color)
    }
}

/** A thin rounded bar filled to [fraction]. */
@Composable
private fun Meter(fraction: Float, color: Color) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(METER)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, size = size, cornerRadius = r)
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, size = Size(w, size.height), cornerRadius = r)
    }
}

/** HAL and NIFTY 50 side by side, as on the desk. Tapping either opens Market. */
@Composable
internal fun TickerTiles(spot: QuoteEntity?, benchmark: QuoteEntity?, holidays: Map<LocalDate, String>? = null, onOpen: () -> Unit) {
    val today = LocalDate.now(IST)
    fun day(q: QuoteEntity?) = q?.let {
        MarketCalendar.dayWord(MarketCalendar.sessionOf(Instant.ofEpochMilli(it.asOfMillis).atZone(IST), holidays), today)
    }.orEmpty()
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TickerTile("NSE · HAL", spot, day(spot), rupees = true, Modifier.weight(1f).fillMaxHeight(), onOpen)
        TickerTile("NIFTY 50", benchmark, day(benchmark), rupees = false, Modifier.weight(1f).fillMaxHeight(), onOpen)
    }
}

@Composable
private fun TickerTile(label: String, q: QuoteEntity?, day: String, rupees: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    VimanaCard(modifier, onClick = onOpen) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (q == null) {
                Text("No price yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            Text((if (rupees) "₹" else "") + IndianFormat.price(Paise(q.lastPaise)), style = MaterialTheme.typography.titleLarge.merge(NumberStyle),
                maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 20.sp))
            val prev = q.previousClosePaise?.takeIf { it != 0L }
            if (prev != null) {
                val pct = (q.lastPaise - prev) * PERCENT / prev
                Text(
                    buildAnnotatedString {
                        withStyle(NumberStyle.toSpanStyle()) { append(IndianFormat.percent(pct)) }
                        append(" $day")
                    },
                    style = MaterialTheme.typography.labelMedium, color = signColor(pct), maxLines = 1,
                )
            }
        }
    }
}

/** Today's paper idea, or why there is none. Tapping opens Ideas. */
@Composable
internal fun TodayIdeaCard(idea: TodayIdea?, onOpen: () -> Unit) {
    val colors = LocalVimanaColors.current
    VimanaCard(onClick = onOpen) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Today's idea", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Pill("Paper only", colors.warning, colors.warning.copy(alpha = TAG_ALPHA))
            }
            val sig = idea?.signal?.signal
            if (sig == null) {
                Text(idea?.status ?: "Not checked yet. Open Ideas to check.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val long = sig.side == Direction.LONG
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(if (long) "Buy" else "Sell", if (long) colors.gain else colors.loss, if (long) colors.gainSoft else colors.lossSoft)
                    Text(sig.instrument.label, style = MaterialTheme.typography.titleSmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IdeaFigure("Entry", "${IndianFormat.price(sig.entryLow)}–${IndianFormat.price(sig.entryHigh)}", Modifier.weight(1f))
                    IdeaFigure("Stop", IndianFormat.price(sig.stop), Modifier.weight(1f), colors.loss)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IdeaFigure("Target 1", IndianFormat.price(sig.target1), Modifier.weight(1f), colors.gain)
                    IdeaFigure("Target 2", IndianFormat.price(sig.target2), Modifier.weight(1f), colors.gain)
                }
            }
            Text("Open in Ideas ›", style = MaterialTheme.typography.labelLarge, color = colors.info)
        }
    }
}

@Composable
private fun IdeaFigure(label: String, value: String, modifier: Modifier, color: Color? = null) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), fontWeight = FontWeight.SemiBold, maxLines = 1,
            color = color ?: MaterialTheme.colorScheme.onSurface, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp))
    }
}

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)
private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMM yyyy")
private const val PERCENT = 100.0
private const val TAG_ALPHA = 0.12f
private const val CAP_ALPHA = 0.7f
private val METER = 6.dp

private const val HIT_ALPHA = 0.12f
