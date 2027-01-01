package `in`.smkt.vimana.ui.ask

import `in`.smkt.vimana.core.ask.AskFacts
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.data.settings.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.core.ask.AskMode
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.ask.AskContext
import `in`.smkt.vimana.data.closingStatus
import `in`.smkt.vimana.data.ask.AskOutcome
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.data.db.ChatMessageEntity
import `in`.smkt.vimana.data.db.PastChat
import `in`.smkt.vimana.ui.analysis.analysisStateFlow
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow

@OptIn(ExperimentalCoroutinesApi::class)
class AskViewModel(private val c: AppContainer) : ViewModel() {
    data class Pending(val question: String, val mode: AskMode, val topics: List<Topic>)

    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    private val conversationId = MutableStateFlow<Long?>(null)
    val mode = MutableStateFlow(AskMode.STANDARD)
    val busy = MutableStateFlow(false)
    val pending = MutableStateFlow<Pending?>(null)
    /** What is typed but not sent, kept while you go back to another screen. */
    val typed = MutableStateFlow("")
    /** Earlier chats kept on the phone, newest first. */
    val pastChats: StateFlow<List<PastChat>> = c.ask.pastChats().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val openChat: StateFlow<Long?> get() = conversationId
    /** Shows an earlier chat again; the next question continues it. */
    fun openPast(id: Long) { if (!busy.value) conversationId.value = id }

    /** Question handed over from another screen, shown in the input box; take it once. */
    val prefill: StateFlow<String?> = c.askPrefill
    fun prefill(question: String) { c.askPrefill.value = question }
    fun consumePrefill() { c.askPrefill.value = null }

    private val analysis = analysisStateFlow(c.database, kotlinx.coroutines.flow.flowOf(ChartRange.M3), newsLabels = c.news.labels)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val portfolio = c.portfolio.state.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val plans = c.plans.state.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What the app holds, so suggestions only offer questions it can answer. */
    val facts: StateFlow<AskFacts> = kotlinx.coroutines.flow.combine(
        portfolio, plans, analysis,
    ) { p, pl, a ->
        AskFacts(
            hasPositions = p?.summary?.valuations?.isNotEmpty() == true,
            hasHedge = p?.hedge != null,
            lossLeft = (p?.lossRecovery?.remainingRealised?.value ?: 0) > 0,
            hasPlans = pl?.plans?.isNotEmpty() == true,
            hasChain = a?.derivatives != null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AskFacts())

    val messages: StateFlow<List<ChatMessageEntity>> = conversationId
        .flatMapLatest { id -> if (id == null) kotlinx.coroutines.flow.flowOf(emptyList()) else c.ask.conversation(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Completes once history is loaded (or cleared), so a quick first question is never lost or sent to a hidden chat. */
    private val ready = CompletableDeferred<Unit>()

    init {
        viewModelScope.launch {
            try {
                val s = c.settings.settings.first()
                if (!s.keepChatHistory) c.ask.deleteAll()
                conversationId.value = c.ask.conversationIds().first().firstOrNull() ?: System.currentTimeMillis()
            } finally { ready.complete(Unit) }
        }
    }

    fun send(question: String, choice: ShareChoice = ShareChoice.ASK, modeOverride: AskMode? = null) {
        val q = question.trim()
        if (q.isEmpty() || busy.value) return
        val m = modeOverride ?: mode.value
        pending.value = null
        viewModelScope.launch {
            busy.value = true
            try {
                ready.await()
                val cid = conversationId.value ?: System.currentTimeMillis().also { conversationId.value = it }
                val sections = kotlinx.coroutines.withContext(Dispatchers.Default) {
                    // A question sent as Ask opens used to be answered "no transactions recorded" before the data had loaded.
                    withTimeoutOrNull(LOAD_MS) { combine(analysis, portfolio, plans) { a, p, pl -> a != null && p != null && pl != null }.first { it } }
                    val levels = c.settings.settings.first().closingLevels
                    AskContext.build(analysis.value, portfolio.value, plans.value, levels, closingStatus(c.database, levels, LocalDate.now(IST)))
                }
                when (val o = c.ask.ask(cid, q, m, settings.value, sections, choice)) {
                    is AskOutcome.NeedsConsent -> pending.value = Pending(q, m, o.privateTopics)
                    AskOutcome.Answered -> Unit
                }
            } finally { busy.value = false }
        }
    }

    fun answerConsent(choice: ShareChoice) {
        val p = pending.value ?: return
        send(p.question, choice, p.mode)
    }

    /** Closed without choosing: nothing is sent, and the question goes back into the input box unless something new is typed. */
    fun dismissConsent() {
        pending.value?.let { if (typed.value.isBlank()) prefill(it.question) }
        pending.value = null
    }

    fun newChat() = viewModelScope.launch {
        if (!settings.value.keepChatHistory) conversationId.value?.let { c.ask.delete(it) }
        conversationId.value = System.currentTimeMillis()
    }

    private companion object {
        /** Longest wait for stored data before answering with what is there. */
        const val LOAD_MS = 10_000L
    }
}
