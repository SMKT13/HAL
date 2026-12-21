package `in`.smkt.vimana.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.core.strategy.TrendSignal.Action
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle

/**
 * "Exit and re-entry": what the 20/50-day trend rule says about the open HAL book today. Analysis only; it never
 * places or closes anything, and it uses daily closes, so it changes at most once a day.
 */
@Composable
internal fun TrendCard(s: TrendSignal?, netDelta: Double?, partial: Boolean) {
    if (s == null) return
    val colors = LocalVimanaColors.current
    val tone: Color = when (s.action) {
        Action.HOLD, Action.RE_ENTER -> colors.gain
        Action.EXIT -> colors.loss
        Action.WAIT -> colors.warning
    }
    SectionCard("Exit and re-entry", trailing = s.exposure.label) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(TrendView.headline(s), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = tone,
                modifier = Modifier.semantics { heading() })
            Text("Close ${TrendView.price(s.close)} on ${TrendView.date(s)}", style = MaterialTheme.typography.bodyMedium.merge(NumberStyle))
            Text(TrendView.reason(s), style = MaterialTheme.typography.bodyMedium)
            Text(TrendView.next(s), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        TrendView.warning(s, netDelta)?.let {
            HorizontalDivider(color = colors.cardBorder)
            Text(it, style = MaterialTheme.typography.bodyMedium,
                color = if (s.belowWarning) colors.warning else MaterialTheme.colorScheme.onSurface)
        }
        s.history?.let { Note(TrendView.history(it)) }
        if (partial) Note("An option leg has no delta yet (no IV in the chain), so only futures and shares set the direction.")
        Note("Rule: long while HAL's 20-day EMA is above its 50-day EMA, on daily closes. " +
            "It was the steadiest of 7 rules tested on HAL 2019-2026. Analysis only, not advice.")
    }
}
