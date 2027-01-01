package `in`.smkt.vimana.ui.signals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.core.ai.AiBriefing
import `in`.smkt.vimana.core.ai.BriefingKind
import `in`.smkt.vimana.core.ai.ParsedBriefing
import `in`.smkt.vimana.data.ask.AiBriefingRepository
import `in`.smkt.vimana.data.ask.BriefingDataBuilder
import java.time.LocalDate
import `in`.smkt.vimana.data.closingStatus
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.ask.BriefingOutcome
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.data.db.AiBriefingEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.ui.analysis.analysisStateFlow

/** A saved briefing; [briefing] is null only if a saved row can no longer be read. */
data class AiBriefingItem(val row: AiBriefingEntity, val briefing: AiBriefing?)

/** Optional Gemini briefings on the Ideas tab. Nothing is sent until the user taps Generate. */
class AiBriefingViewModel(private val c: AppContainer) : ViewModel() {
    val history: StateFlow<List<AiBriefingItem>> = c.aiBriefings.history()
        .map { rows -> rows.map { AiBriefingItem(it, (AiBriefingRepository.read(it) as? ParsedBriefing.Ok)?.briefing) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), emptyList())
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    /** Set when positions would be shared and the user has not agreed in Settings: the screen asks first. */
    val consent = MutableStateFlow<Pair<BriefingKind, String>?>(null)

    fun generate(kind: BriefingKind, focus: String, choice: ShareChoice = ShareChoice.ASK) {
        if (busy.value) return
        consent.value = null
        viewModelScope.launch {
            busy.value = true
            try {
                // Read once, when asked: nothing is watched in the background.
                val analysis = analysisStateFlow(c.database, flowOf(ChartRange.M3)).first()
                val data = withContext(Dispatchers.Default) {
                    val levels = c.settings.settings.first().closingLevels
                    val today = LocalDate.now(IST)
                    BriefingDataBuilder.build(analysis, c.portfolio.state.first(), c.plans.state.first(), c.signals.state.first().inputs,
                        today, levels, closingStatus(c.database, levels, today))
                }
                message.value = when (val o = c.aiBriefings.generate(kind, focus, c.settings.settings.first(), data, choice)) {
                    is BriefingOutcome.Saved -> null
                    BriefingOutcome.NeedsConsent -> { consent.value = kind to focus; null }
                    is BriefingOutcome.Failed -> o.reason
                }
            } finally { busy.value = false }
        }
    }

    fun cancelConsent() { consent.value = null }

    /** "Send to Trade Tracker": adds the plan as an AI idea, scored by the same rules as the others. */
    fun send(item: AiBriefingItem, option: Boolean) = viewModelScope.launch {
        val b = item.briefing ?: return@launch
        val plan = (if (option) b.optionsPlan else b.futuresPlan) ?: return@launch
        val (id, msg) = c.signals.trackAi(plan, b.kind, option, b.headline)
        if (id != null) c.aiBriefings.markSent(item.row.id, option, id)
        message.value = msg
    }

    private companion object {
        const val STOP_MS = 5_000L
    }
}
