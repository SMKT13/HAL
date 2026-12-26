package `in`.smkt.vimana.ui.ask

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.PastChat
import `in`.smkt.vimana.ui.common.CardAction
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

const val EXPLAIN_QUESTION = "Explain my Today tab: how far I am from recovering my lifetime loss, which action items matter most for my " +
    "open positions and trade plans, and what HAL's support and resistance mean for them."
internal const val ASK_LABEL = "Explain my Today page"

private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** "Past chats": earlier chats by their first question, to read or carry on. */
@Composable
internal fun PastChatsMenu(chats: List<PastChat>, current: Long?, enabled: Boolean, onOpen: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        CardAction(onClick = { open = true }, enabled = enabled) { Text("Past chats", maxLines = 1) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            chats.filter { it.id != current }.forEach { c ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.widthIn(max = 260.dp)) {
                            Text(c.question, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Instant.ofEpochMilli(c.startedAt).atZone(IST).format(DAY), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = { onOpen(c.id); open = false },
                )
            }
        }
    }
}
