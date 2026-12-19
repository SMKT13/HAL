package `in`.smkt.vimana.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.PaceFit
import `in`.smkt.vimana.core.planning.PaceNeed
import `in`.smkt.vimana.core.planning.PaceReality
import `in`.smkt.vimana.ui.common.Pill
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.VimanaColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * "Is this pace realistic?": the target pace as the HAL move it needs with one futures lot, against how often HAL has
 * moved that far. Shown inside the Loss recovery card under the pace rows. Display only.
 */
@Composable
internal fun PaceRealityRows(perSession: Paise?, perMonth: Paise?, lot: Int?, moves: MoveRanges?) {
    HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
    Text("Is this pace realistic?", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    val p = PaceReality.of(perSession, perMonth, lot, moves)
    if (p == null) {
        Text(
            when {
                lot == null -> "Needs the HAL lot size. It loads with the option chain on the next Market refresh."
                else -> "Needs about a year of HAL daily prices. They load with the next refresh on a trading day."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NeedRow("Each trading day", p.day, "of days")
        NeedRow("Each month", p.month, "of 21-session spells")
    }
    Text(
        "With 1 lot (${p.quantity} shares) at ₹${"%,.0f".format(Locale.ROOT, p.lastClose)}. It assumes you catch the whole move in your " +
            "favour, before charges, so real trades need more. From HAL's stored daily closes: past moves, not a forecast.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun NeedRow(label: String, n: PaceNeed, windows: String) {
    val v = LocalVimanaColors.current
    val color = fitColor(n.fit, v)
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Pill(n.fit.label, color, color.copy(alpha = PILL_ALPHA))
        }
        Text(
            "${IndianFormat.rupees(n.needed, showPaise = false)} needs a ${"%,.0f".format(Locale.ROOT, n.points)}-point move " +
                "(${pct(n.pct)}). HAL moved that much on ${(n.shareOfWindows * 100).roundToInt()}% $windows; " +
                "the typical move is ${n.medianPct?.let(::pct) ?: "—"}.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun fitColor(f: PaceFit, v: VimanaColors): Color = when (f) {
    PaceFit.COMMON -> v.gain
    PaceFit.STRETCH -> v.info
    PaceFit.RARE -> v.warning
    PaceFit.EXTREME -> v.loss
}

private fun pct(x: Double) = "%.1f%%".format(Locale.ROOT, x)

private const val PILL_ALPHA = 0.16f
