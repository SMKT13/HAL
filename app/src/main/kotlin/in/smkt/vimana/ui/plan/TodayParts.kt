package `in`.smkt.vimana.ui.plan

import androidx.compose.runtime.getValue
import `in`.smkt.vimana.ui.common.RollingText
import `in`.smkt.vimana.ui.common.fillIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import `in`.smkt.vimana.ui.common.MISSING
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.VimanaCard
import `in`.smkt.vimana.ui.common.signColor
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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

/** Top of Today: a ring for the share recovered, what is left, what came back, and the room left this month. */
@Composable
internal fun RecoveryHero(r: PlanningReport, recovery: LossRecovery?) {
    val colors = LocalVimanaColors.current
    val g = r.gap
    VimanaCard {
        Row(
            Modifier.padding(20.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val progress = if (g.goalReached) 1.0 else recovery?.progress
            ProgressRing(progress)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (g.goalReached) {
                    Pill("Goal reached: lifetime loss is zero", colors.gain, colors.gainSoft)
                    return@Column
                }
                Text("Still to recover", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                RollingText(g.remainingRealised.value, rs(g.remainingRealised), MaterialTheme.typography.headlineMedium.merge(NumberStyle),
                    fontWeight = FontWeight.Bold,
                    color = if (g.remainingRealised.value > 0) MaterialTheme.colorScheme.onSurface else colors.gain)
                recovery?.takeIf { it.startingLoss.value > 0 }?.let {
                    // Only the figure is monospaced, so the words can wrap like normal text on a narrow phone.
                    Text(
                        buildAnnotatedString {
                            withStyle(NumberStyle.toSpanStyle()) { append(IndianFormat.rupees(it.recoveredSoFar, showPaise = false, signed = true)) }
                            append(" recovered so far")
                        },
                        style = MaterialTheme.typography.labelLarge, color = signColor(it.recoveredSoFar.value.toDouble()),
                    )
                }
                r.guard.roomLeft?.let {
                    Text("Loss cap this month: ${rs(it)} left", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } ?: g.onPace?.let {
                    Text(if (it) "On pace for your target" else "Behind pace for your target", style = MaterialTheme.typography.labelMedium,
                        color = if (it) colors.gain else colors.warning)
                }
            }
        }
    }
}

/** Ring with the recovered share in the middle; a dash when no starting loss is entered. */
@Composable
private fun ProgressRing(progress: Double?) {
    val colors = LocalVimanaColors.current
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val label = progress?.let { "%.1f%%".format(it * PERCENT) } ?: MISSING
    Box(Modifier.size(RING).semantics { contentDescription = progress?.let { "$label recovered" } ?: "No starting loss entered" },
        contentAlignment = Alignment.Center) {
        val shown by fillIn((progress ?: 0.0).coerceIn(0.0, 1.0).toFloat())
        Canvas(Modifier.size(RING)) {
            val w = RING_STROKE.toPx()
            val d = size.minDimension - w
            val tl = Offset(w / 2, w / 2)
            drawArc(track, 0f, FULL, false, tl, Size(d, d), style = Stroke(w))
            val sweep = shown * FULL
            if (sweep > 0f) drawArc(colors.gain, START, sweep, false, tl, Size(d, d), style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(label, style = MaterialTheme.typography.titleSmall.merge(NumberStyle), fontWeight = FontWeight.Bold)
    }
}

/** HAL spot in one line. Tapping opens Market. */
@Composable
internal fun SpotRow(spot: QuoteEntity?, onOpen: () -> Unit) {
    VimanaCard(onClick = onOpen) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("HAL", style = MaterialTheme.typography.titleMedium)
                Text("NSE · tap for chart", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (spot == null) {
                Text("No price yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val last = Paise(spot.lastPaise)
                val prev = spot.previousClosePaise?.takeIf { it != 0L }
                val pct = prev?.let { (spot.lastPaise - it) * PERCENT / it }
                Column(horizontalAlignment = Alignment.End) {
                    Text(IndianFormat.price(last), style = MaterialTheme.typography.titleMedium.merge(NumberStyle))
                    if (prev != null && pct != null) {
                        Text(IndianFormat.signed((spot.lastPaise - prev) / PERCENT) + " (" + IndianFormat.percent(pct) + ")",
                            style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = signColor(pct))
                    }
                }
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
                Text("Paper only", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val sig = idea?.signal?.signal
            if (sig == null) {
                Text(idea?.status ?: "Not checked yet. Open Ideas to check.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val long = sig.side == Direction.LONG
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (long) "Buy" else "Sell", if (long) colors.gain else colors.loss, if (long) colors.gainSoft else colors.lossSoft)
                Text(sig.instrument.label, style = MaterialTheme.typography.titleSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IdeaFigure("Entry", "${IndianFormat.price(sig.entryLow)}–${IndianFormat.price(sig.entryHigh)}", Modifier.weight(1.4f))
                IdeaFigure("Stop", IndianFormat.price(sig.stop), Modifier.weight(1f))
                IdeaFigure("Target", IndianFormat.price(sig.target1), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun IdeaFigure(label: String, value: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)
private const val PERCENT = 100.0
private const val FULL = 360f
private const val START = -90f
private val RING = 96.dp
private val RING_STROKE = 10.dp
