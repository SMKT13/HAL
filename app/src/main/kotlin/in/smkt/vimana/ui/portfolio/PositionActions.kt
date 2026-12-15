package `in`.smkt.vimana.ui.portfolio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.data.PlanView
import `in`.smkt.vimana.ui.common.MISSING
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What an expanded position card can do; each opens the same dialog or sheet as before. */
internal class PositionActions(
    val onManage: (Position) -> Unit,
    val onAlert: (Position) -> Unit,
    val onRoll: (Position) -> Unit,
    val onPlan: () -> Unit,
)

/**
 * The open trade plan for a position, if one exists with both a stop and a first target.
 * Matched by instrument; the newest open plan wins.
 */
internal fun planFor(pos: Position, plans: List<PlanView>): PlanView? =
    plans.filter { it.instrument.key == pos.instrument.key && it.openQty > 0 }
        .maxByOrNull { it.entity.id }

/**
 * Expanded part of a position row: stop-to-target bar from its plan, quick facts, and actions on the card
 * (inspired by Groww's expanded positions view). Read only: every button opens an existing dialog.
 */
@Composable
internal fun PositionExpanded(
    pos: Position, mark: Paise?, delta: Double?, plan: PlanView?, today: LocalDate, actions: PositionActions,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val stop = plan?.plan?.stopLoss
        val target = plan?.plan?.target1
        if (stop != null && target != null) StopTargetBar(stop, target, mark, plan.plan.direction)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val days = pos.instrument.expiry?.let { ChronoUnit.DAYS.between(today, it).coerceAtLeast(0) }
            Fact("Delta", deltaText(delta) ?: MISSING, Modifier.weight(1f))
            Fact("Days left", days?.toString() ?: MISSING, Modifier.weight(1f))
            Fact("Plan", if (plan == null) "None" else if (stop == null) "No stop" else "Set", Modifier.weight(1f),
                warn = plan == null || stop == null)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val alert = { actions.onAlert(pos) }
            val manage = { actions.onManage(pos) }
            val roll = { actions.onRoll(pos) }
            if (plan == null) {
                FilledTonalButton(onClick = actions.onPlan, modifier = Modifier.weight(1f).heightIn(min = MIN_TAP),
                    contentPadding = TIGHT) { Label("Add plan") }
            } else {
                FilledTonalButton(onClick = alert, modifier = Modifier.weight(1f).heightIn(min = MIN_TAP),
                    contentPadding = TIGHT) { Label("Alert") }
            }
            OutlinedButton(onClick = manage, modifier = Modifier.weight(1f).heightIn(min = MIN_TAP),
                    contentPadding = TIGHT) { Label("Manage") }
            if (pos.instrument.expiry != null) {
                OutlinedButton(onClick = roll, modifier = Modifier.weight(1f).heightIn(min = MIN_TAP),
                    contentPadding = TIGHT) { Label("Roll") }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, maxLines = 1, softWrap = false)

@Composable
private fun Fact(label: String, value: String, modifier: Modifier, warn: Boolean = false) {
    Column(
        modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge.merge(NumberStyle), fontWeight = FontWeight.SemiBold,
            color = if (warn) LocalVimanaColors.current.warning else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** Where the mark sits between the plan's stop and first target. Red end = stop side, green end = target side. */
@Composable
private fun StopTargetBar(stop: Paise, target: Paise, mark: Paise?, direction: Direction) {
    val colors = LocalVimanaColors.current
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val dot = MaterialTheme.colorScheme.onSurface
    val lo = minOf(stop.value, target.value).toDouble()
    val hi = maxOf(stop.value, target.value).toDouble()
    val frac = mark?.let { ((it.value - lo) / (hi - lo).coerceAtLeast(1.0)).coerceIn(0.0, 1.0) }
    // For a short the stop is the high end, so the bar is drawn the other way round: stop always on the left.
    val shown = frac?.let { if (direction == Direction.LONG) it else 1 - it }
    val desc = "Stop ${IndianFormat.price(stop)}, target ${IndianFormat.price(target)}" +
        (mark?.let { ", price ${IndianFormat.price(it)}" } ?: ", no price")
    Column(Modifier.semantics { contentDescription = desc }) {
        Row {
            Text("SL ${IndianFormat.price(stop)}", style = MaterialTheme.typography.labelSmall.merge(NumberStyle),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("TGT ${IndianFormat.price(target)}", style = MaterialTheme.typography.labelSmall.merge(NumberStyle),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.fillMaxWidth().height(16.dp)) {
            val h = 4.dp.toPx()
            val y = size.height / 2 - h / 2
            val r = CornerRadius(h / 2)
            drawRoundRect(track, Offset(0f, y), Size(size.width, h), r)
            drawRoundRect(colors.loss.copy(alpha = 0.6f), Offset(0f, y), Size(size.width * EDGE, h), r)
            drawRoundRect(colors.gain.copy(alpha = 0.6f), Offset(size.width * (1 - EDGE), y), Size(size.width * EDGE, h), r)
            shown?.let { drawCircle(dot, 6.dp.toPx(), Offset((size.width * it).toFloat(), size.height / 2)) }
        }
    }
}

/** Header-row toggle semantics, so TalkBack says whether the card is open. */
internal fun Modifier.expandToggle(open: Boolean, onToggle: () -> Unit): Modifier =
    clickable(onClickLabel = if (open) "Collapse" else "Expand", onClick = onToggle)
        .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }

private const val EDGE = 0.2f
private val MIN_TAP = 44.dp
private val TIGHT = PaddingValues(horizontal = 8.dp)

@Composable
internal fun ExpandArea(open: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(open) { content() }
