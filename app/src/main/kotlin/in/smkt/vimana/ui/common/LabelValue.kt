package `in`.smkt.vimana.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A label and its value. They sit side by side, value at the end, when both fit on one line. Otherwise the value
 * moves under the label and gets the full width, so a long value can never squeeze the label into a column one
 * letter wide (seen on a phone in 1.6.1 with "Defence peers" and "Your open positions").
 */
@Composable
fun LabelValue(
    label: @Composable () -> Unit,
    value: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    lineGap: Dp = 2.dp,
) {
    // Each slot holds exactly one element (a Text at every call site).
    Layout(contents = listOf(label, value), modifier = modifier) { (labels, values), c ->
        val l = labels.single()
        val v = values.single()
        val gapPx = gap.roundToPx()
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val lw = l.maxIntrinsicWidth(Constraints.Infinity)
        val vw = v.maxIntrinsicWidth(Constraints.Infinity)
        if (!c.hasBoundedWidth || lw + gapPx + vw <= c.maxWidth) {
            val lp = l.measure(loose.copy(maxWidth = lw))
            val vp = v.measure(loose.copy(maxWidth = vw))
            val width = if (c.hasBoundedWidth) c.maxWidth else c.constrainWidth(lw + gapPx + vw)
            val height = c.constrainHeight(maxOf(lp.height, vp.height))
            layout(width, height) {
                lp.place(0, (height - lp.height) / 2)
                vp.place(width - vp.width, (height - vp.height) / 2)
            }
        } else {
            val full = loose.copy(maxWidth = c.maxWidth)
            val lp = l.measure(full)
            val vp = v.measure(full)
            val top = lp.height + lineGap.roundToPx()
            layout(c.maxWidth, c.constrainHeight(top + vp.height)) {
                lp.place(0, 0)
                vp.place(0, top)
            }
        }
    }
}
