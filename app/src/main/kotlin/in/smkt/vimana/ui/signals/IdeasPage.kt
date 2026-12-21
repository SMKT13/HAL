package `in`.smkt.vimana.ui.signals

import androidx.compose.foundation.lazy.LazyListScope
import `in`.smkt.vimana.core.analysis.EventStudy
import `in`.smkt.vimana.core.market.DayStatus
import `in`.smkt.vimana.core.signals.Scorecard
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.SignalsState

/** Ideas' pages (1.12.0): today's briefing and ideas first, then how they have done, then your own ideas and tools. */
enum class IdeasPage(val label: String) { TODAY("Today"), RECORD("Track record"), TOOLS("Tools") }

@Suppress("LongParameterList")
internal fun LazyListScope.todayPage(
    s: SignalsState, costPaise: Long, busy: Boolean, msg: String?, onUpdate: () -> Unit, takes: TakeActions,
    briefing: BriefingUi, ai: AiBriefingUi?, pastDays: EventStudy?,
) {
    item { IdeasHeader(briefing.calendar, Scorecard.of(s.ledger).trades, busy, msg, onUpdate) }
    item { WindowsCard(briefing) }
    s.post?.let { p -> item { PostCard(p) } } ?: s.live?.let { l -> item { LiveCard(l) } }
    item { BriefingCard(s.briefing, s.contract?.label, s.issueStatus) }
    val latestDay = s.ledger.firstOrNull()?.signal?.issuedAt?.atZone(IST)?.toLocalDate()
    s.ledger.filter { it.signal.issuedAt.atZone(IST).toLocalDate() == latestDay }.forEach { x ->
        item(key = "card-${x.signal.id}") {
            SignalCard(x, s.yours.firstOrNull { it.signal.id == x.signal.id }, s.takes[x.signal.id], costPaise, takes,
                s.events[x.signal.issuedAt.atZone(IST).toLocalDate()])
        }
    }
    ai?.let { a -> item(key = "ai-briefing") { AiBriefingCard(a) } }
    item { InputsCard(s.inputs, briefing.calendar?.status == DayStatus.OPEN) }
    pastDays?.let { p -> item(key = "past-days") { PastDaysCard(p) } }
}

