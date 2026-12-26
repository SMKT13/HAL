package `in`.smkt.vimana.data.ask

import `in`.smkt.vimana.core.ask.AskEngine
import `in`.smkt.vimana.core.ask.AskMode
import `in`.smkt.vimana.core.ask.Section
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.data.db.ChatMessageEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.AppSettings

/** How the user answered the portfolio-sharing question for one message. */
enum class ShareChoice { ASK, SHARE_ONCE, WITHOUT_PORTFOLIO, LOCAL_ONLY }

sealed interface AskOutcome {
    data object Answered : AskOutcome
    /** The question needs portfolio data, Gemini is on, and the user has not consented. */
    data class NeedsConsent(val privateTopics: List<Topic>) : AskOutcome
}

class AskRepository(
    private val db: VimanaDatabase,
    private val gemini: GeminiClient,
    private val hasGeminiKey: () -> Boolean,
) {
    fun conversation(id: Long) = db.chat().observeConversation(id)
    fun conversationIds() = db.chat().observeConversationIds()
    fun pastChats() = db.chat().observePastChats()
    suspend fun delete(id: Long) = db.chat().deleteConversation(id)
    suspend fun deleteAll() = db.chat().deleteAll()

    suspend fun ask(
        conversationId: Long, question: String, mode: AskMode, settings: AppSettings,
        sections: Map<Topic, Section>, choice: ShareChoice,
    ): AskOutcome {
        val q = question.trim()
        require(q.isNotEmpty())
        val topics = AskEngine.topicsFor(q, mode)
        val external = settings.externalAiEnabled && hasGeminiKey() && choice != ShareChoice.LOCAL_ONLY
        val privateTopics = topics.filter { it.private }
        if (external && privateTopics.isNotEmpty() && !settings.aiPortfolioConsent && choice == ShareChoice.ASK) {
            return AskOutcome.NeedsConsent(privateTopics)
        }
        val now = System.currentTimeMillis()
        db.chat().insert(ChatMessageEntity(conversationId = conversationId, role = "USER", text = q, mode = mode.name, provider = "LOCAL", sharedPortfolio = false, atMillis = now))

        if (!external) {
            reply(conversationId, AskEngine.localAnswer(q, mode, sections), mode, "LOCAL", false)
            return AskOutcome.Answered
        }
        val share = settings.aiPortfolioConsent || choice == ShareChoice.SHARE_ONCE
        val sent = sections.values.filter { share || !it.topic.private }
            .filter { mode == AskMode.DEEP_RESEARCH || it.topic in topics || !it.topic.private }
        val withheld = privateTopics.isNotEmpty() && !share
        try {
            val a = gemini.generate(settings.geminiModel, AskEngine.SYSTEM_PROMPT, AskEngine.externalPrompt(q, mode, sent), webSearch = mode == AskMode.DEEP_RESEARCH)
            val text = buildString {
                append(a.text)
                if (a.sources.isNotEmpty()) {
                    append("\n\n**Web sources**\n")
                    a.sources.take(8).forEach { (t, u) -> append("- [").append(t).append("](").append(u).append(")\n") }
                }
                if (withheld) append("\n\n_Your portfolio was not shared, so this answer does not cover it._")
                append("\n\n_Answered by Gemini (${settings.geminiModel}) from app data")
                append(if (share && sent.any { it.topic.private }) ", including your portfolio" else "")
                append(". Not investment advice._")
            }
            reply(conversationId, text.trim(), mode, "GEMINI", share && sent.any { it.topic.private })
        } catch (e: GeminiException) {
            reply(conversationId, "Gemini was unavailable (${e.message}). Answer from data on this device:\n\n" + AskEngine.localAnswer(q, mode, sections), mode, "LOCAL", false)
        }
        return AskOutcome.Answered
    }

    private suspend fun reply(cid: Long, text: String, mode: AskMode, provider: String, shared: Boolean) {
        db.chat().insert(ChatMessageEntity(conversationId = cid, role = "ASSISTANT", text = text, mode = mode.name, provider = provider, sharedPortfolio = shared, atMillis = System.currentTimeMillis()))
    }
}
