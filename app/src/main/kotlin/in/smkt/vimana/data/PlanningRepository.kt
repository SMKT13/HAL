package `in`.smkt.vimana.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow

import `in`.smkt.vimana.core.analysis.TechnicalSnapshot
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketClock
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.OpenPlanInput
import `in`.smkt.vimana.core.planning.PlanningEngine
import `in`.smkt.vimana.core.planning.PlanningInput
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.core.planning.SpotInput
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Feeds the Plan tab. It only gathers state the other repositories already computed and hands it
 * to [PlanningEngine]; it writes nothing and sends nothing anywhere.
 */
class PlanningRepository(
    private val db: VimanaDatabase,
    private val portfolio: Flow<PortfolioState>,
    private val plans: Flow<PlansState>,
    private val settings: Flow<AppSettings>,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now(IST) },
) {
    private data class Stored(
        val quotes: Map<String, QuoteEntity>, val daily: List<CandleEntity>, val technicals: TechnicalSnapshot?, val high: Double?,
    )

    private val market = combine(db.market().observeQuotes(), db.market().observeCandles(MarketKeys.SPOT, "1d")) { q, c ->
        val core = c.map { it.toCore() }
        Stored(q.associateBy { it.instrumentKey }, c, TechnicalSnapshot.of(core), core.maxOfOrNull { it.high })
    }

    val report: Flow<PlanningReport> = combine(portfolio, plans, settings, market, minuteTicks()) { p, pl, s, m, _ ->
        val now = clock()
        val (quotes, daily, tech, high) = m
        val session = MarketClock.session(now, s.holidays)
        PlanningEngine.build(
            PlanningInput(
                today = now.toLocalDate(),
                session = session,
                summary = p.summary,
                recovery = p.lossRecovery,
                openPlans = pl.plans.filter { it.openQty > 0 }.map { v ->
                    OpenPlanInput(v.entity.id, v.instrument.key, v.instrument.label, v.plan.direction,
                        v.plan.stopLoss, v.plan.target1, v.plan.target2,
                        quotes[v.instrument.key]?.takeIf { it.asOfMillis >= v.plan.entryTime.toEpochMilli() }?.let { Paise(it.lastPaise) })
                },
                spot = quotes[MarketKeys.SPOT]?.let { SpotInput(Paise(it.lastPaise), it.source, isStale(it, session, now, s.holidays)) },
                technicals = tech,
                storedHigh = high,
                monthlyLossCap = s.monthlyLossCapPaise?.let(::Paise),
                targetDate = s.recoveryTargetEpochDay?.let(LocalDate::ofEpochDay),
                entries = PlanningInput.entriesOf(p.transactions.map { it.toCore() }),
                closing = closingStatus(s.closingLevels, daily, p.transactions, now.toLocalDate()),
            ),
        )
    }.flowOn(Dispatchers.Default)

    companion object {
        private const val TICK_MS = 60_000L

        /** Re-evaluates session, staleness and "today" each minute even when no data changes. */
        private fun minuteTicks() = flow { while (true) { emit(Unit); delay(TICK_MS) } }

        private val STALE_OPEN: Duration = Duration.ofMinutes(20)
        private val STALE_CLOSED: Duration = Duration.ofDays(3)

        /**
         * Stale: older than 20 minutes while the market is open, otherwise older than 3 days. Over a long weekend the last
         * session's price can be older than that and is still the latest there is.
         */
        fun isStale(q: QuoteEntity, session: MarketClock.Session, now: ZonedDateTime, holidays: Map<LocalDate, String>?): Boolean {
            val at = Instant.ofEpochMilli(q.asOfMillis).atZone(now.zone)
            val age = Duration.between(at, now)
            if (session == MarketClock.Session.OPEN) return age > STALE_OPEN
            return age > STALE_CLOSED && at.toLocalDate().isBefore(MarketCalendar.previousTradingDay(now.toLocalDate(), holidays))
        }
    }
}
