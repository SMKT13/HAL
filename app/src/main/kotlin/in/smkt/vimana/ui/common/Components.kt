package `in`.smkt.vimana.ui.common

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.selection.selectableGroup

import androidx.compose.foundation.border

import androidx.compose.foundation.layout.FlowRow

import androidx.compose.foundation.layout.ExperimentalLayoutApi

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign

/** Card container: hairline border on light themes, tonal fill on dark ones. */
@Composable
fun VimanaCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    // Flat card: one step lighter than the ground; a hairline border only where the theme sets one (light).
    val v = LocalVimanaColors.current
    val colors = CardDefaults.cardColors(containerColor = v.cardFill, contentColor = MaterialTheme.colorScheme.onSurface)
    val border = if (v.cardBorder.alpha > 0f) BorderStroke(1.dp, v.cardBorder) else null
    val elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = colors, border = border, elevation = elevation, content = content)
    } else {
        Card(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = colors, border = border, elevation = elevation, content = content)
    }
}

/** Open state of a collapsible card and how to flip it. */
class SectionCollapse(val open: Boolean, val onToggle: () -> Unit)

/**
 * Lets a screen make some [SectionCard]s collapsible by title without changing each card. Returns null for a card
 * that always stays open. Default: every card is fixed open.
 */
val LocalSectionCollapse = androidx.compose.runtime.staticCompositionLocalOf<(String) -> SectionCollapse?> { { null } }

@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, trailing: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val collapse = LocalSectionCollapse.current(title)
    val open = collapse?.open ?: true
    VimanaCard(modifier) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val header = if (collapse == null) Modifier else Modifier
                .clickable(onClickLabel = if (open) "Collapse $title" else "Expand $title", onClick = collapse.onToggle)
                .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
            Row(header.heightIn(min = if (collapse == null) 0.dp else 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                trailing?.let {
                    // Bounded so a long caption can never squeeze the title (it once wrapped one letter per line).
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).widthIn(max = 180.dp))
                }
                if (collapse != null) {
                    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "chevron")
                    Text("⌄", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp).graphicsLayer { rotationZ = turn }.clearAndSetSemantics {})
                }
            }
            androidx.compose.animation.AnimatedVisibility(open) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
            }
        }
    }
}

/** Section heading placed outside cards, Groww-style lists. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null && onAction != null) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onAction).padding(8.dp))
        }
    }
}

/** Shown for a value the app does not have: a quiet dash, read by TalkBack as "Unavailable". Never zero. */
const val MISSING = "—"

/** Semantics for a missing value so screen readers say "Unavailable" instead of "dash". */
fun Modifier.missing(isMissing: Boolean): Modifier = if (isMissing) semantics { contentDescription = "Unavailable" } else this

/** A label/value row. A null value is shown as a quiet dash ("Unavailable" to TalkBack), never as zero. */
@Composable
fun ValueRow(label: String, value: String?, valueColor: Color? = null) {
    // Merged so TalkBack reads "label, value" as one item.
    LabelValue(
        label = { Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        value = {
            Text(
                value ?: MISSING,
                style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
                fontWeight = FontWeight.Medium,
                color = when {
                    value == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    valueColor != null -> valueColor
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.missing(value == null),
            )
        },
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    )
}

/** Small stat block: caption over a value, optional coloured sub-line. Used in 2-column grids. */
@Composable
fun StatTile(label: String, value: String?, modifier: Modifier = Modifier, sub: String? = null, subColor: Color? = null) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(value ?: MISSING, style = MaterialTheme.typography.titleMedium.merge(NumberStyle),
            color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, maxLines = 1,
            modifier = Modifier.missing(value == null))
        sub?.let { Text(it, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = subColor ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
    }
}

/** Two stat tiles per row. */
@Composable
fun StatGrid(tiles: List<@Composable (Modifier) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** Rounded tinted label, e.g. "Bullish" or "+2.4%". */
@Composable
fun Pill(text: String, color: Color, background: Color, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = color, fontWeight = FontWeight.SemiBold,
        modifier = modifier.background(background, MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun pnlColor(p: Paise?) = when {
    p == null || p.value == 0L -> MaterialTheme.colorScheme.onSurface
    p.value > 0 -> LocalVimanaColors.current.gain
    else -> LocalVimanaColors.current.loss
}

@Composable
fun signColor(x: Double?) = when {
    x == null || x == 0.0 -> MaterialTheme.colorScheme.onSurfaceVariant
    x > 0 -> LocalVimanaColors.current.gain
    else -> LocalVimanaColors.current.loss
}

@Composable
fun MoneyRow(label: String, amount: Paise?, signed: Boolean = true) =
    ValueRow(label, amount?.let { IndianFormat.rupees(it, showPaise = false, signed = signed) }, if (signed) pnlColor(amount) else null)

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pulsing placeholder block shown while data loads, instead of a blank screen. */
@Composable
fun Shimmer(height: Dp, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val a by t.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    Box(modifier.fillMaxWidth().height(height).alpha(a).background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.medium))
}

@Composable
fun LoadingSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Shimmer(28.dp, Modifier.fillMaxWidth(0.4f))
        Shimmer(44.dp, Modifier.fillMaxWidth(0.6f))
        Shimmer(220.dp)
        Shimmer(120.dp)
        Shimmer(120.dp)
    }
}

/** Primary call to action: solid accent, dark text, pill shape. */
@Composable
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, leading: String? = null) {
    val v = LocalVimanaColors.current
    Row(
        modifier
            .clip(CircleShape)
            .background(v.accent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val on = MaterialTheme.colorScheme.onPrimary
        leading?.let { Text(it, color = on, style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics {}) }
        Text(text, color = on, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

/** Filter chips (sub-sections, ranges): the selected one is filled, the rest outlined. Wraps if they do not fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> PillTabs(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { item ->
            val on = item == selected
            Text(
                label(item),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                color = if (on) scheme.surface else scheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.clip(CircleShape)
                    .then(if (on) Modifier.background(scheme.onSurface) else Modifier.border(1.dp, scheme.outline, CircleShape))
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(item) })
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/** An error or warning message that TalkBack announces when it appears (polite live region). */
@Composable
fun ErrorText(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
