package `in`.smkt.vimana.data.ask

import `in`.smkt.vimana.core.ai.AiBriefingEncoder
import `in`.smkt.vimana.core.ai.AiBriefingParser
import `in`.smkt.vimana.core.ai.AiBriefingPrompt
import `in`.smkt.vimana.core.ai.BriefingKind
import `in`.smkt.vimana.core.ai.Grounding
import `in`.smkt.vimana.core.ai.ParsedBriefing
import `in`.smkt.vimana.core.ask.Section
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.AiBriefingEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.data.IST
import java.time.Instant

sealed interface BriefingOutcome {
    data class Saved(val id: Long) : BriefingOutcome
    /** Positions would be sent and the user has not agreed yet: ask first. */
    data object NeedsConsent : BriefingOutcome
    data class Failed(val reason: String) : BriefingOutcome
}

/** What the briefing is built from: app data sections, the exact open-leg labels, and the reference price. */
data class BriefingData(val sections: Map<Topic, Section>, val legs: List<String>, val reference: Paise?)

/**
 * Optional Gemini briefings. Only app data is sent, positions only with consent, and a reply is saved only
 * after [AiBriefingParser] has checked it. Nothing here places or suggests an order to a broker.
 */
class AiBriefingRepository(
    private val db: VimanaDatabase,
    private val gemini: GeminiClient,
    private val hasKey: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun history(limit: Int = HISTORY) = db.aiBriefings().observeRecent(limit)

    suspend fun generate(kind: BriefingKind, focus: String?, settings: AppSettings, data: BriefingData, choice: ShareChoice): BriefingOutcome {
        val blocked = when {
            !settings.externalAiEnabled || !hasKey() -> "AI briefings use Gemini. Turn on external AI and save a key in Settings first."
            data.reference == null -> "No HAL price is stored yet. Refresh on the Analysis tab first."
            choice == ShareChoice.LOCAL_ONLY -> "Cancelled."
            else -> null
        }
        val hasPrivate = data.sections.keys.any { it.private }
        return when {
            blocked != null -> BriefingOutcome.Failed(blocked)
            hasPrivate && !settings.aiPortfolioConsent && choice == ShareChoice.ASK -> BriefingOutcome.NeedsConsent
            else -> call(kind, focus, settings, data, share = settings.aiPortfolioConsent || choice == ShareChoice.SHARE_ONCE)
        }
    }

    private suspend fun call(kind: BriefingKind, focus: String?, settings: AppSettings, data: BriefingData, share: Boolean): BriefingOutcome {
        val sent = data.sections.values.filter { share || !it.topic.private }
        val legs = if (share) data.legs else emptyList()
        val prompt = AiBriefingPrompt.user(kind, sent, focus, legs)
        val reply = try {
            gemini.generate(settings.geminiModel, AiBriefingPrompt.SYSTEM, prompt, webSearch = false, json = true).text
        } catch (e: GeminiException) {
            return BriefingOutcome.Failed("Gemini was unavailable: ${e.message}")
        }
        return when (val p = AiBriefingParser.parse(reply, kind, Grounding(data.reference, legs.toSet()))) {
            is ParsedBriefing.Rejected -> BriefingOutcome.Failed("Gemini's reply did not pass the checks, so nothing is shown (${p.reason}). Try again.")
            is ParsedBriefing.Ok -> {
                val at = now()
                val id = db.aiBriefings().insert(
                    AiBriefingEntity(
                        epochDay = Instant.ofEpochMilli(at).atZone(IST).toLocalDate().toEpochDay(), kind = kind.name, createdAtMillis = at,
                        model = settings.geminiModel, json = AiBriefingEncoder.encode(p.briefing),
                        sharedPortfolio = share && sent.any { it.topic.private }, focus = AiBriefingPrompt.cleanFocus(focus),
                    ),
                )
                BriefingOutcome.Saved(id)
            }
        }
    }

    suspend fun markSent(briefingId: Long, option: Boolean, signalId: Long) =
        if (option) db.aiBriefings().markOptionSent(briefingId, signalId) else db.aiBriefings().markFuturesSent(briefingId, signalId)

    companion object {
        const val HISTORY = 30

        /** Re-reads a saved briefing. Saved rows were already checked, so only the shape is checked again. */
        fun read(row: AiBriefingEntity) =
            AiBriefingParser.parse(row.json, BriefingKind.valueOf(row.kind), Grounding.SAVED)
    }
}
