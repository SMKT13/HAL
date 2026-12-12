package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.charges.FeeRates
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Trade Tracker audit engine on small hand-made candle sequences. Long idea: entry zone 5000–5010,
 * stop 4950, T1 5060, T2 5100, 1 lot of 150. Each sequence is a full session of flat bars with a few
 * bars changed by minute index from 09:15.
 */
class TrackerEngineTest {
    private val day = LocalDate.of(2026, 12, 10)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private fun p(r: String) = Paise.of(r)
    private fun at(d: LocalDate, h: Int, m: Int): Instant = d.atTime(LocalTime.of(h, m)).atZone(SignalScorer.IST).toInstant()
    private fun session(price: Double, vararg bars: Pair<Int, Candle>, drop: Set<Int> = emptySet(), d: LocalDate = day) =
        (0 until 375).filter { it !in drop }.map { i -> bars.toMap()[i] ?: Candle(at(d, 9, 15).plusSeconds(60L * i), price, price, price, price, 100) }
    private fun bar(i: Int, o: Double, h: Double, l: Double, c: Double, d: LocalDate = day) = i to Candle(at(d, 9, 15).plusSeconds(60L * i), o, h, l, c, 100)
    private fun idea(rules: RuleVersion = RuleVersion.V3_1, issued: Instant = at(day, 8, 45)) =
        Signal(1, fut, Direction.LONG, p("5000"), p("5010"), p("4950"), p("5060"), p("5100"), Validity.INTRADAY, SignalSource.PRE_MARKET, issued, rules)
    private val nse = CostModel.nse(FeeRates.DEFAULTS, slippageTicks = 1, tick = Paise(5))

    private fun state(o: Outcome) = TrackerState.of(o)

    @Test fun stopAndTargetTwoInOneBarIsAmbiguousInV31ButStopInV30() {
        // Fills at 5005 on the first bar; bar 30 spans 4940–5110, reaching both the stop and T2.
        val c = session(5005.0, bar(30, 5005.0, 5110.0, 4940.0, 5000.0))
        val v31 = SignalScorer.score(idea(), c, costModel = nse)
        assertIs<Outcome.Ambiguous>(v31); assertEquals(at(day, 9, 45), v31.time); assertEquals(TrackerState.AMBIGUOUS, state(v31))
        val v30 = SignalScorer.score(idea(RuleVersion.V3_0), c)
        assertIs<Outcome.Closed>(v30); assertEquals(ExitReason.STOP, v30.reason) // unchanged: locked v3.0 results stay valid
    }

    @Test fun ambiguousIsLeftOutOfWinRateAndPnl() {
        val c = session(5005.0, bar(30, 5005.0, 5110.0, 4940.0, 5000.0))
        val win = session(5005.0, bar(30, 5005.0, 5100.05, 5005.0, 5090.0))
        val card = Scorecard.of(listOf(
            ScoredSignal(idea(), SignalScorer.score(idea(), c, costModel = nse)),
            ScoredSignal(idea(), SignalScorer.score(idea(), win, costModel = nse)),
        ))
        assertEquals(1, card.trades); assertEquals(1, card.wins); assertEquals(0, card.losses); assertEquals(1, card.ambiguous)
        assertEquals(2, card.triggered)
    }

    @Test fun targetTwoNetOfChargesAndSlippage() {
        // Entry 5005, exit 5100: gross 95 × 150 = ₹14,250.
        val o = SignalScorer.score(idea(), session(5005.0, bar(30, 5005.0, 5100.05, 5005.0, 5090.0)), costModel = nse)
        assertIs<Outcome.Closed>(o); assertEquals(TrackerState.T2_HIT, state(o))
        assertEquals(p("14250"), o.gross)
        // Charges: brokerage 40 + STT 382.50 + exchange 27.74 + SEBI 1.52 + stamp 15.02 + GST 12.47 = ₹479.25.
        assertEquals(Paise(47_925), o.costs.fees)
        assertEquals(Paise(1_500), o.costs.slippage)           // 1 tick × 2 sides × 150 = ₹15
        assertEquals(Paise(1_425_000 - 47_925 - 1_500), o.net)
        assertEquals(o.gross - o.costs.fees - o.costs.slippage, o.net)
        assertEquals(o.net.value.toDouble() / (55 * 150 * 100), o.r, 1e-9) // risk 5005 − 4950 = 55 per unit
        assertEquals(at(day, 9, 45), o.t1HitAt) // T1 and T2 passed in the same bar
    }

    @Test fun mfeAndMaeFollowThePathAfterEntry() {
        // Entry bar fills at 5005 and dips to 4980 (MAE 25); its own high is ignored for MFE. Price then sits at 5065
        // (past T1, so T1 becomes the stop), peaks at 5070 at bar 10 and dips to 5058 at bar 20: out at the trailed T1.
        val c = session(5065.0,
            bar(0, 5005.0, 5009.0, 4980.0, 5005.0),
            bar(10, 5065.0, 5070.0, 5065.0, 5068.0),
            bar(20, 5065.0, 5065.0, 5058.0, 5059.0),
        )
        val o = SignalScorer.score(idea(), c, costModel = nse)
        assertIs<Outcome.Closed>(o); assertEquals(TrackerState.T1_HIT, state(o)); assertEquals(ExitReason.TRAIL_T1, o.reason)
        assertEquals(p("5060"), o.exitPrice) // trailed stop sits at T1
        assertEquals(at(day, 9, 35), o.exitTime)
        assertEquals(p("65"), o.excursion!!.mfe)   // 5070 − 5005
        assertEquals(p("25"), o.excursion!!.mae)   // 5005 − 4980
    }

    @Test fun stopHitIsSlHit() {
        val o = SignalScorer.score(idea(), session(5005.0, bar(40, 5000.0, 5001.0, 4945.0, 4946.0)), costModel = nse)
        assertIs<Outcome.Closed>(o); assertEquals(TrackerState.SL_HIT, state(o)); assertEquals(p("4950"), o.exitPrice)
        assertNull(o.t1HitAt)
    }

    @Test fun pendingTriggeredAndT1HitWhileOpen() {
        val morning = session(5030.0).take(60) // never reaches 5010 yet
        assertEquals(TrackerState.PENDING, state(SignalScorer.score(idea(), morning, costModel = nse)))
        val filled = session(5005.0).take(60)
        assertEquals(TrackerState.TRIGGERED, state(SignalScorer.score(idea(), filled, costModel = nse)))
        val past = session(5005.0, bar(30, 5005.0, 5065.0, 5005.0, 5064.0)).take(31) // data ends at the bar that passed T1
        val o = SignalScorer.score(idea(), past, costModel = nse)
        assertIs<Outcome.Live>(o); assertEquals(TrackerState.T1_HIT, state(o)); assertEquals(at(day, 9, 45), o.t1HitAt)
    }

    @Test fun expiredUntriggeredWhenZoneNeverReached() {
        assertEquals(TrackerState.EXPIRED_UNTRIGGERED, state(SignalScorer.score(idea(), session(5030.0), costModel = nse)))
    }

    @Test fun missingBarsGiveNoData() {
        val c = session(5005.0, bar(200, 5000.0, 5001.0, 4945.0, 4946.0), drop = (20 until 60).toSet())
        assertEquals(TrackerState.NO_DATA, state(SignalScorer.score(idea(), c, costModel = nse)))
    }

    @Test fun barsBeforeTheIdeaWasIssuedAreIgnored() {
        // Issued at 10:00; a 09:30 dip into the zone must not count. After 10:00 price stays above 5010.
        val c = session(5030.0, bar(15, 5030.0, 5030.0, 5005.0, 5030.0))
        assertEquals(TrackerState.EXPIRED_UNTRIGGERED, state(SignalScorer.score(idea(issued = at(day, 10, 0)), c, costModel = nse)))
    }

    @Test fun expiryDayCloseIsTheOnlyEndOfDayExit() {
        val exp = fut.expiry!!
        val c = session(5005.0) + session(5020.0, d = exp) + session(5020.0, d = exp.plusDays(1))
        val o = SignalScorer.score(idea(), c, costModel = nse)
        assertIs<Outcome.Closed>(o); assertEquals(TrackerState.EXPIRY_EXIT, state(o)); assertEquals(at(exp, 15, 29), o.exitTime)
    }

    @Test fun sameInputsAlwaysGiveTheSameResult() {
        val c = session(5005.0, bar(30, 5005.0, 5100.05, 5005.0, 5090.0))
        assertEquals(SignalScorer.score(idea(), c, costModel = nse), SignalScorer.score(idea(), c.shuffled(java.util.Random(7)), costModel = nse))
    }

    @Test fun v31ModesAreTrackedIndependentlyButV30KeepsOneActiveIdea() {
        fun sig(id: Long, src: SignalSource, rules: RuleVersion) = idea(rules).copy(id = id, source = src, issuedAt = at(day, 8, 45).plusSeconds(id))
        val v31 = SignalLedger.resolve(listOf(sig(1, SignalSource.PRE_MARKET, RuleVersion.V3_1), sig(2, SignalSource.LIVE, RuleVersion.V3_1)), emptyMap()) { Outcome.Waiting }
        assertEquals(listOf(Outcome.Waiting, Outcome.Waiting), v31.map { it.outcome })
        val v30 = SignalLedger.resolve(listOf(sig(1, SignalSource.PRE_MARKET, RuleVersion.V3_0), sig(2, SignalSource.LIVE, RuleVersion.V3_0)), emptyMap()) { Outcome.Waiting }
        assertIs<Outcome.NotTaken>(v30[1].outcome)
    }
}
