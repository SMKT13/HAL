package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.GuardStatus
import `in`.smkt.vimana.core.planning.MonthGuard
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.SignalsState
import `in`.smkt.vimana.ui.common.LabelValue
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.common.VimanaCard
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

/** This month's loss against the cap you set, as a bar; nothing when no cap is set. */
@Composable
internal fun CapBar(guard: MonthGuard) {
    val cap = guard.cap ?: return
    val colors = LocalVimanaColors.current
    val lost = Paise(maxOf(0L, -guard.realisedThisMonth.value))
    val share = if (cap.value > 0) (lost.value.toDouble() / cap.value).coerceIn(0.0, 1.0) else 1.0
    val color = when (guard.status) {
        GuardStatus.HIT -> colors.loss
        GuardStatus.NEAR -> colors.warning
        else -> colors.warning.copy(alpha = CAP_ALPHA)
    }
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
internal fun Meter(fraction: Float, color: Color) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(METER)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, size = size, cornerRadius = r)
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, size = Size(w, size.height), cornerRadius = r)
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
private const val TAG_ALPHA = 0.12f
private const val CAP_ALPHA = 0.7f
private val METER = 6.dp
