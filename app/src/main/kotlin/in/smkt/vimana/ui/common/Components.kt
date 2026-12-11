package `in`.smkt.vimana.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.theme.LocalVimanaColors
import `in`.smkt.vimana.ui.theme.NumberStyle

@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, trailing: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                trailing?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            content()
        }
    }
}

/** A label/value row. A null value is shown as "Unavailable", never as zero. */
@Composable
fun ValueRow(label: String, value: String?, valueColor: androidx.compose.ui.graphics.Color? = null) {
    // Merged so TalkBack reads "label, value" as one item.
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            value ?: "Unavailable",
            style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
            color = when {
                value == null -> LocalVimanaColors.current.stale
                valueColor != null -> valueColor
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
fun pnlColor(p: Paise?) = when {
    p == null || p.value == 0L -> MaterialTheme.colorScheme.onSurface
    p.value > 0 -> LocalVimanaColors.current.gain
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
