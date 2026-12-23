package `in`.smkt.vimana.ui.portfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.core.strategy.TrendSignal.Action
import `in`.smkt.vimana.core.strategy.TrendSignal.Exposure
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

/** How the trend signal is coloured: good, amber, or a loss-coloured exit. */
internal enum class TrendTone { GOOD, CAUTION, EXIT }

internal fun trendTone(s: TrendSignal): TrendTone = when {
    s.stale || s.action == Action.WAIT || s.action == Action.CHECK -> TrendTone.CAUTION
    s.action == Action.EXIT -> TrendTone.EXIT
    // The rule was only ever tested for longs, so a short is never endorsed.
    s.exposure == Exposure.SHORT -> TrendTone.CAUTION
    else -> TrendTone.GOOD
}

/** The one or two words on the Today card's tag. */
internal fun trendTag(s: TrendSignal): String = when {
    s.stale -> "Out of date"
    s.action == Action.HOLD && s.exposure == Exposure.SHORT -> "Not tested"
    else -> s.action.label
}

/** The signal's colour, the same on Portfolio and Today. */
@Composable
internal fun trendColor(s: TrendSignal): Color = when (trendTone(s)) {
    TrendTone.GOOD -> LocalVimanaColors.current.gain
    TrendTone.EXIT -> LocalVimanaColors.current.loss
    TrendTone.CAUTION -> LocalVimanaColors.current.warning
}
