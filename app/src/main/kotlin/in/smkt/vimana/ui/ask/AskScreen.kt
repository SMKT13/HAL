package `in`.smkt.vimana.ui.ask

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.core.ask.AskMode
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.data.db.ChatMessageEntity
import `in`.smkt.vimana.ui.AskViewModel

private val SUGGESTIONS = listOf(
    "What is HAL trading at?",
    "What do RSI and MACD say?",
    "What is the PCR and OI build-up?",
    "What is my open P&L?",
    "What is my break-even and max loss?",
    "What if HAL falls 10%?",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskScreen(factory: ViewModelProvider.Factory, onOpenSettings: () -> Unit) {
    val vm: AskViewModel = viewModel(factory = factory)
    val messages by vm.messages.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mode == AskMode.STANDARD, { vm.mode.value = AskMode.STANDARD }, label = { Text("Standard") })
            FilterChip(mode == AskMode.DEEP_RESEARCH, { vm.mode.value = AskMode.DEEP_RESEARCH }, label = { Text("Deep research") })
            Box(Modifier.weight(1f))
            TextButton(onClick = { vm.newChat() }, enabled = !busy) { Text("New chat") }
        }
        Text(
            if (settings.externalAiEnabled && settings.geminiConnected) "Answers by Gemini from app data" +
                (if (settings.aiPortfolioConsent) "; portfolio sharing on" else "; asks before sharing your portfolio")
            else "Answers on this device from stored data",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))

        if (messages.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ask Vimana", style = MaterialTheme.typography.titleMedium)
                Text("Ask about HAL, your positions and your hedge. Numbers always come from data stored in the app; when something is missing, Vimana says so.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SUGGESTIONS.forEach { s -> AssistChip(onClick = { vm.send(s) }, label = { Text(s) }, enabled = !busy) }
                }
                if (!settings.geminiConnected) TextButton(onClick = onOpenSettings) { Text("Add a Gemini key in Settings (optional)") }
            }
        } else {
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages, key = { it.id }) { Bubble(it) }
            }
        }

        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text(if (mode == AskMode.DEEP_RESEARCH) "Ask for a full review…" else "Ask a question…") },
                maxLines = 4,
            )
            TextButton(onClick = { vm.send(input); input = "" }, enabled = !busy && input.isNotBlank()) { Text("Send") }
        }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = vm::dismissConsent,
            title = { Text("Share your portfolio with Gemini?") },
            text = {
                Text("This question needs: ${p.topics.joinToString { it.title.lowercase() }}. Answering it with Gemini sends those details " +
                    "(positions, P&L, hedge figures) to Google. Nothing is sent unless you choose to.")
            },
            confirmButton = { TextButton(onClick = { vm.answerConsent(ShareChoice.SHARE_ONCE) }) { Text("Share this time") } },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { vm.answerConsent(ShareChoice.LOCAL_ONLY) }) { Text("Answer on device only") }
                    TextButton(onClick = { vm.answerConsent(ShareChoice.WITHOUT_PORTFOLIO) }) { Text("Gemini without portfolio") }
                }
            },
        )
    }
}

@Composable
private fun Bubble(m: ChatMessageEntity) {
    val user = m.role == "USER"
    Box(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 340.dp)
                .background(if (user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                .padding(10.dp)
                .semantics { contentDescription = (if (user) "You: " else "Vimana: ") + m.text },
        ) {
            Text(if (user) AnnotatedString(m.text) else markdown(m.text, MaterialTheme.colorScheme.primary),
                style = MaterialTheme.typography.bodyMedium,
                color = if (user) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            if (!user && m.sharedPortfolio) Text("Portfolio data was shared with Gemini", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

/** Small Markdown subset: **bold**, _italic_, [text](url), "- " bullets and "#" headings. */
internal fun markdown(src: String, linkColor: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    val token = Regex("""\*\*(.+?)\*\*|(?<![\w])_(.+?)_(?![\w])|\[([^\]]+)]\((https?://[^)\s]+)\)|\*(.+?)\*""")
    src.lines().forEachIndexed { i, raw ->
        if (i > 0) append('\n')
        var line = raw
        val heading = Regex("^#{1,4}\\s+").find(line)
        if (heading != null) line = "**" + line.substring(heading.range.last + 1) + "**"
        if (line.startsWith("- ") || line.startsWith("* ")) { append("• "); line = line.substring(2) }
        var pos = 0
        token.findAll(line).forEach { m ->
            append(line.substring(pos, m.range.first))
            val g = m.groupValues
            when {
                g[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(g[1]) }
                g[2].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[2]) }
                g[3].isNotEmpty() -> withLink(LinkAnnotation.Url(g[4])) {
                    withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) { append(g[3]) }
                }
                else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[5]) }
            }
            pos = m.range.last + 1
        }
        append(line.substring(pos))
    }
}
