package `in`.smkt.vimana.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

/** One line of a [LinkRows] card: what it opens, an optional second line, and a short value before the arrow. */
class Link(
    val title: String,
    val subtitle: String? = null,
    val trailing: String? = null,
    val trailingColor: Color? = null,
    val titleColor: Color? = null,
    val onClick: () -> Unit,
)

/** A card of rows that each open something, with hairlines between them. */
@Composable
fun LinkRows(links: List<Link>, modifier: Modifier = Modifier) {
    VimanaCard(modifier) {
        links.forEachIndexed { i, l ->
            if (i > 0) HorizontalDivider(color = LocalVimanaColors.current.cardBorder)
            LinkRow(l)
        }
    }
}

@Composable
internal fun LinkRow(l: Link) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = l.onClick).semantics(mergeDescendants = true) {}
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(l.title, style = MaterialTheme.typography.titleSmall, color = l.titleColor ?: MaterialTheme.colorScheme.onSurface)
            l.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
        }
        l.trailing?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = l.trailingColor ?: muted, maxLines = 1) }
        Text("›", style = MaterialTheme.typography.titleMedium, color = muted, modifier = Modifier.clearAndSetSemantics {})
    }
}
