package `in`.smkt.vimana.ui.ask

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.data.settings.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AskViewModel(private val c: AppContainer) : ViewModel() {
    data class Pending(val question: String, val mode: `in`.smkt.vimana.core.ask.AskMode, val topics: List<`in`.smkt.vimana.core.ask.Topic>)

    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val mode = kotlinx.coroutines.flow.MutableStateFlow(`in`.smkt.vimana.core.ask.AskMode.STANDARD)
    val busy = kotlinx.coroutines.flow.MutableStateFlow(false)
    val pending = kotlinx.coroutines.flow.MutableStateFlow<Pending?>(null)
    /** Question handed over from the Plan tab, shown in the input box; take it once. */
    val prefill: StateFlow<String?> = c.askPrefill
    fun consumePrefill() { c.askPrefill.value = null }
    private val conversationId = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)

    private val analysis = `in`.smkt.vimana.ui.analysis.analysisStateFlow(c.database, kotlinx.coroutines.flow.flowOf(`in`.smkt.vimana.core.analysis.ChartRange.M3))
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val portfolio = c.portfolio.state.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val plans = c.plans.state.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val messages: StateFlow<List<`in`.smkt.vimana.data.db.ChatMessageEntity>> = conversationId
        .flatMapLatest { id -> if (id == null) kotlinx.coroutines.flow.flowOf(emptyList()) else c.ask.conversation(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Completes once history is loaded (or cleared), so a quick first question is never lost or sent to a hidden chat. */
    private val ready = kotlinx.coroutines.CompletableDeferred<Unit>()

    init {
        viewModelScope.launch {
            try {
                val s = c.settings.settings.first()
                if (!s.keepChatHistory) c.ask.deleteAll()
                conversationId.value = c.ask.conversationIds().first().firstOrNull() ?: System.currentTimeMillis()
            } finally { ready.complete(Unit) }
        }
    }

    fun send(question: String, choice: `in`.smkt.vimana.data.ask.ShareChoice = `in`.smkt.vimana.data.ask.ShareChoice.ASK, modeOverride: `in`.smkt.vimana.core.ask.AskMode? = null) {
        val q = question.trim()
        if (q.isEmpty() || busy.value) return
        val m = modeOverride ?: mode.value
        pending.value = null
        viewModelScope.launch {
            busy.value = true
            try {
                ready.await()
                val cid = conversationId.value ?: System.currentTimeMillis().also { conversationId.value = it }
                val sections = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    `in`.smkt.vimana.data.ask.AskContext.build(analysis.value, portfolio.value, plans.value)
                }
                when (val o = c.ask.ask(cid, q, m, settings.value, sections, choice)) {
                    is `in`.smkt.vimana.data.ask.AskOutcome.NeedsConsent -> pending.value = Pending(q, m, o.privateTopics)
                    `in`.smkt.vimana.data.ask.AskOutcome.Answered -> Unit
                }
            } finally { busy.value = false }
        }
    }

    fun answerConsent(choice: `in`.smkt.vimana.data.ask.ShareChoice) {
        val p = pending.value ?: return
        send(p.question, choice, p.mode)
    }
    fun dismissConsent() { pending.value = null }

    fun newChat() = viewModelScope.launch {
        if (!settings.value.keepChatHistory) conversationId.value?.let { c.ask.delete(it) }
        conversationId.value = System.currentTimeMillis()
    }
}
