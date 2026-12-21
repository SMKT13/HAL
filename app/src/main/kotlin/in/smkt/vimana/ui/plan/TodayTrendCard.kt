package `in`.smkt.vimana.ui.plan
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

/** One line from the Exit and re-entry card; tapping opens Portfolio, where the full card is. */
@Composable
internal fun TodayTrendCard(s: `in`.smkt.vimana.core.strategy.TrendSignal, onOpen: () -> Unit) {
    val colors = LocalVimanaColors.current
    val tone = when (s.action) {
        `in`.smkt.vimana.core.strategy.TrendSignal.Action.HOLD, `in`.smkt.vimana.core.strategy.TrendSignal.Action.RE_ENTER -> colors.gain
        `in`.smkt.vimana.core.strategy.TrendSignal.Action.EXIT -> colors.loss
        `in`.smkt.vimana.core.strategy.TrendSignal.Action.WAIT -> colors.warning
    }
    VimanaCard(onClick = onOpen) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Exit and re-entry", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Pill(s.action.label, tone, tone.copy(alpha = TREND_TAG_ALPHA))
            }
            Text(`in`.smkt.vimana.ui.portfolio.TrendView.headline(s), style = MaterialTheme.typography.bodyMedium, color = tone)
            if (s.belowWarning) Text("Closed below the warning line: consider cutting futures size.",
                style = MaterialTheme.typography.bodySmall, color = colors.warning)
            Text("Open in Portfolio ›", style = MaterialTheme.typography.labelLarge, color = colors.info)
        }
    }
}

private const val TREND_TAG_ALPHA = 0.12f
