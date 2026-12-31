package `in`.smkt.vimana.data

import java.time.Instant
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.CostModel
import `in`.smkt.vimana.core.signals.CostRule
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.SignalLedger
import `in`.smkt.vimana.core.signals.SignalScorer
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import kotlinx.coroutines.flow.map

/**
 * Scores open signals against stored one-minute bars and locks finished ones.
 * Locked rows are never rescored, so a published result cannot change later.
 */
internal class SignalScoring(
    private val db: VimanaDatabase,
    private val cost: suspend () -> Long,
    private val nseCosts: suspend () -> CostModel,
    /** The time contracts are checked for expiry against; the repository's own clock. */
    private val now: () -> Instant,
) {
    suspend fun score() {
        val rows = db.signals().all()
        val open = rows.filter { it.lockedAtMillis == null }
        if (open.isEmpty()) return
        val c = cost()
        val flat = CostModel.flat(Paise(c))
        val nse = nseCosts()
        val keys = open.flatMap { listOfNotNull(it.instrumentKey(), it.toSignal().levelsOn?.key) }.distinct()
        val bars = keys.associateWith { k -> db.market().candles(k, "1m").map { it.toCore() } }
        val locked = rows.filter { it.lockedAtMillis != null }.associate { it.id to it.toOutcome() }
        val resolved = SignalLedger.resolve(rows.map { it.toSignal() }, locked) { s ->
            val levels = s.levelsOn ?: s.instrument
            SignalScorer.score(s, bars[levels.key].orEmpty(), optionBars = if (s.isOption) bars[s.instrument.key].orEmpty() else emptyList(),
                costModel = if (s.rules.costs == CostRule.CHARGES_AND_SLIPPAGE) nse else flat,
                asOf = now())
        }
        val at = System.currentTimeMillis()
        val byId = rows.associateBy { it.id }
        for (r in resolved) {
            val row = byId.getValue(r.signal.id)
            if (row.lockedAtMillis != null) continue
            persist(row.id, r.outcome, at)
        }
    }

    private suspend fun persist(id: Long, outcome: Outcome, now: Long) {
        when (val o = outcome) {
            Outcome.Waiting -> db.signals().progress(id, "WAITING", null, null)
            is Outcome.Live -> {
                db.signals().details(id, o.t1HitAt?.toEpochMilli(), o.excursion?.mfe?.value, o.excursion?.mae?.value, null, null)
                db.signals().progress(id, "LIVE", o.entryTime.toEpochMilli(), o.entryPrice?.value)
            }
            is Outcome.Closed -> {
                db.signals().details(id, o.t1HitAt?.toEpochMilli(), o.excursion?.mfe?.value, o.excursion?.mae?.value,
                    o.costs.fees.value, o.costs.slippage.value)
                db.signals().lock(id, "CLOSED", o.entryTime.toEpochMilli(), o.entryPrice.value, o.exitTime.toEpochMilli(),
                    o.exitPrice.value, o.reason.name, o.gross.value, o.net.value, o.costs.total.value, o.r, o.completeness, null, now)
            }
            is Outcome.Ambiguous -> db.signals().lock(id, "AMBIGUOUS", o.entryTime.toEpochMilli(), o.entryPrice.value, o.time.toEpochMilli(),
                null, null, null, null, null, null, o.completeness, "Stop and Target 2 in the same minute: result unknown", now)
            Outcome.Expired -> lockPlain(id, "EXPIRED", "Entry zone not reached in time", now)
            is Outcome.Invalidated -> lockPlain(id, "INVALIDATED", "Opened beyond the stop before entry", now)
            is Outcome.Unscored -> db.signals().lock(id, "UNSCORED", null, null, null, null, null, null, null, null, null, o.completeness,
                "Only ${(o.completeness * PERCENT).toInt()}% of 1-minute bars present", now)
            is Outcome.NotTaken -> lockPlain(id, "NOT_TAKEN", o.why, now)
        }
    }

    private suspend fun lockPlain(id: Long, status: String, note: String, now: Long) =
        db.signals().lock(id, status, null, null, null, null, null, null, null, null, null, null, note, now)

    private companion object {
        const val PERCENT = 100
    }
}
