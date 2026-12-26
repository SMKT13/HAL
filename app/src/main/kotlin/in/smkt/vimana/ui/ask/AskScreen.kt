package `in`.smkt.vimana.ui.ask

import `in`.smkt.vimana.data.settings.AppSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.smkt.vimana.core.ask.AskFacts
import `in`.smkt.vimana.core.ask.AskMode
import `in`.smkt.vimana.core.ask.AskPage
import `in`.smkt.vimana.core.ask.AskSuggestions
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.data.db.ChatMessageEntity
import `in`.smkt.vimana.ui.ask.AskViewModel
import `in`.smkt.vimana.ui.common.CardAction
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskScreen(vm: AskViewModel, page: AskPage, onOpenSettings: () -> Unit) {
    val messages by vm.messages.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val facts by vm.facts.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf(vm.typed.value) }
    LaunchedEffect(input) { vm.typed.value = input }
    // Until something is asked here, an older chat still offers questions about the screen Ask was opened from.
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = { q: String -> asked = true; vm.send(q) }
    val explain = { vm.prefill(EXPLAIN_QUESTION) }.takeIf { page == AskPage.TODAY }
    val prefill by vm.prefill.collectAsStateWithLifecycle()
    LaunchedEffect(prefill) { prefill?.let { input = it; vm.consumePrefill() } }
    val list = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1) }

    Column(Modifier.fillMaxSize()) {
        ChatHeader(vm, mode, busy)
        Text(sourceText(settings), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))

        if (messages.isEmpty()) {
            Welcome(AskSuggestions.starters(facts, page), settings.geminiConnected, busy, Modifier.weight(1f), onOpenSettings, explain, ask)
        } else {
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(messages, key = { it.id }) { Bubble(it) }
            }
        }

        if (messages.isNotEmpty() && input.isEmpty()) {
            if (asked) FollowUps(messages, facts, busy, ask) else SuggestionRow(AskSuggestions.starters(facts, page), busy, explain, ask)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text(if (mode == AskMode.DEEP_RESEARCH) "Ask for a full review…" else "Ask a question…") },
                maxLines = 4, shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedBorderColor = Color.Transparent,
                ),
            )
            FilledIconButton(
                onClick = { ask(input); input = "" }, enabled = !busy && input.isNotBlank(),
                modifier = Modifier.size(48.dp).semantics { contentDescription = "Send" },
            ) { Text("↑", style = MaterialTheme.typography.titleLarge) }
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
            Modifier.widthIn(max = 320.dp)
                .then(
                    // Desk look: your question on a slate bubble; Vimana's reply on a bordered card.
                    if (user) {
                        Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp))
                    } else {
                        val shape = RoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp)
                        Modifier.background(LocalVimanaColors.current.cardFill, shape).border(1.dp, LocalVimanaColors.current.cardBorder, shape)
                    },
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics { contentDescription = (if (user) "You: " else "Vimana: ") + m.text },
        ) {
            Text(if (user) AnnotatedString(m.text) else markdown(m.text, LocalVimanaColors.current.info),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface)
            if (!user && m.sharedPortfolio) Text("Portfolio data was shared with Gemini", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

/** Small Markdown subset: **bold**, _italic_, [text](url), "- " bullets and "#" headings. */
internal fun markdown(src: String, linkColor: Color): AnnotatedString = buildAnnotatedString {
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

@Composable
private fun ModeMenu(mode: AskMode, modifier: Modifier, onMode: (AskMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        CardAction(onClick = { open = true }) {
            Text("Mode: " + (if (mode == AskMode.DEEP_RESEARCH) "Deep research" else "Standard") + " ▾", maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(AskMode.STANDARD to "Standard: quick answer", AskMode.DEEP_RESEARCH to "Deep research: full review").forEach { (m, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { onMode(m); open = false })
            }
        }
    }
}

/** Empty chat: what Ask does and questions to start with. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Welcome(
    starters: List<String>, geminiConnected: Boolean, busy: Boolean, modifier: Modifier,
    onOpenSettings: () -> Unit, onExplain: (() -> Unit)?, onAsk: (String) -> Unit,
) {
    Column(modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("What would you like to know?", style = MaterialTheme.typography.headlineSmall)
        Text("Ask about HAL, your positions and your hedge. Numbers always come from data stored in the app; when something is missing, Vimana says so.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!geminiConnected) CardAction(onClick = onOpenSettings) { Text("Add a Gemini key in Settings (optional)") }
        Text("Try asking", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            onExplain?.let { ExplainChip(it) }
            starters.forEach { q ->
                SuggestionChip(onClick = { onAsk(q) }, label = { Text(q) }, enabled = !busy)
            }
        }
    }
}

/** Follow-ups to the last question asked in this chat. */
@Composable
private fun FollowUps(messages: List<ChatMessageEntity>, facts: AskFacts, busy: Boolean, onAsk: (String) -> Unit) {
    val asked = messages.filter { it.role == "USER" }.map { it.text }
    val last = asked.lastOrNull() ?: return
    SuggestionRow(AskSuggestions.followUps(last, asked.dropLast(1), facts), busy, null, onAsk)
}

/** Suggested questions as one horizontal row, so the chat keeps the space. */
@Composable
private fun SuggestionRow(questions: List<String>, busy: Boolean, onExplain: (() -> Unit)?, onAsk: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        onExplain?.let { ExplainChip(it) }
        questions.forEach { q ->
            SuggestionChip(onClick = { if (!busy) onAsk(q) }, label = { Text(q, maxLines = 1) }, enabled = !busy)
        }
    }
}

/** Puts the long "explain Today" question in the box to read first; nothing is sent until Send is pressed. */
@Composable
private fun ExplainChip(onExplain: () -> Unit) =
    SuggestionChip(onClick = onExplain, label = { Text(ASK_LABEL, maxLines = 1) })

/** Mode, earlier chats and New chat. */
@Composable
private fun ChatHeader(vm: AskViewModel, mode: AskMode, busy: Boolean) {
    val pastChats by vm.pastChats.collectAsStateWithLifecycle()
    val openChat by vm.openChat.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModeMenu(mode, Modifier.weight(1f)) { vm.mode.value = it }
        if (pastChats.any { it.id != openChat }) PastChatsMenu(pastChats, openChat, !busy) { vm.openPast(it) }
        CardAction(onClick = { vm.newChat() }, enabled = !busy) { Text("New chat") }
    }
}

private fun sourceText(s: AppSettings) = when {
    !s.externalAiEnabled || !s.geminiConnected -> "Answers on this device from stored data"
    s.aiPortfolioConsent -> "Answers by Gemini from app data; portfolio sharing on"
    else -> "Answers by Gemini from app data; asks before sharing your portfolio"
}
