package `in`.smkt.vimana.core.signals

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
import kotlin.test.assertTrue

class SignalScorerTest {
    private val day = LocalDate.of(2026, 12, 10)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private fun p(r: String) = Paise.of(r)
    private fun at(d: LocalDate, h: Int, m: Int): Instant = d.atTime(LocalTime.of(h, m)).atZone(SignalScorer.IST).toInstant()

    /** A full session of flat bars at [price], with [overrides] by minute index from 09:15. */
    private fun session(d: LocalDate, price: Double, overrides: Map<Int, Candle> = emptyMap(), drop: Set<Int> = emptySet()) =
        (0 until 375).filter { it !in drop }.map { i ->
            overrides[i] ?: Candle(at(d, 9, 15).plusSeconds(60L * i), price, price, price, price, 100)
        }

    private fun bar(d: LocalDate, i: Int, o: Double, h: Double, l: Double, c: Double) = i to Candle(at(d, 9, 15).plusSeconds(60L * i), o, h, l, c, 100)

    private fun long(issued: Instant = at(day, 8, 45), validity: Validity = Validity.INTRADAY, rules: RuleVersion = RuleVersion.V3_0) =
        Signal(1, fut, Direction.LONG, p("5000"), p("5010"), p("4950"), p("5060"), p("5100"), validity, SignalSource.PRE_MARKET, issued, rules)

    @Test fun targetNeedsOneTickThrough() {
        val touch = session(day, 5005.0, mapOf(bar(day, 30, 5005.0, 5100.0, 5005.0, 5090.0)))
        // Touching T2 is not a fill; it did pass T1, so the fall back to 5005 exits on the trailed stop.
        val o = SignalScorer.score(long(), touch)
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.TRAIL_T1, o.reason)
        val through = session(day, 5005.0, mapOf(bar(day, 30, 5005.0, 5100.05, 5005.0, 5090.0)))
        val t = SignalScorer.score(long(), through)
        assertIs<Outcome.Closed>(t); assertEquals(ExitReason.TARGET2, t.reason); assertEquals(p("5100"), t.exitPrice)
        assertEquals(p("14250"), t.gross) // (5100 - 5005) × 150
    }

    /** Review 2026-12-29: futures now trade past 15:30, and those extra bars hid the same number of missing ones. */
    @Test fun barsAfterTheCashCloseDoNotHideMissingOnes() {
        val late = (375 until 390).map { i -> Candle(at(day, 9, 15).plusSeconds(60L * i), 5005.0, 5005.0, 5005.0, 5005.0, 100) }
        val end = at(day, 15, 44)
        assertEquals(1.0, SignalScorer.completeness(session(day, 5005.0) + late, at(day, 9, 15), end), 1e-9)
        assertEquals(360 / 375.0, SignalScorer.completeness(session(day, 5005.0, drop = (100 until 115).toSet()) + late, at(day, 9, 15), end), 1e-9)
    }

    @Test fun gapThroughStopFillsAtOpen() {
        val c = session(day, 5005.0, mapOf(bar(day, 40, 4900.0, 4920.0, 4890.0, 4910.0)))
        val o = SignalScorer.score(long(), c)
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.STOP, o.reason); assertEquals(p("4900"), o.exitPrice)
    }

    @Test fun stopHitInEntryBarCountsFirstEvenIfTargetAlsoTouched() {
        val c = session(day, 5030.0, mapOf(bar(day, 5, 5030.0, 5200.0, 4940.0, 5000.0)))
        val o = SignalScorer.score(long(), c)
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.STOP, o.reason); assertEquals(p("5010"), o.entryPrice); assertEquals(p("4950"), o.exitPrice)
    }

    @Test fun noEndOfDayExitTradeCarriesToNextSession() {
        val next = day.plusDays(1)
        val c = session(day, 5005.0) + session(next, 5005.0, mapOf(bar(next, 10, 5005.0, 5005.0, 4940.0, 4950.0)))
        val o = SignalScorer.score(long(), c)
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.STOP, o.reason); assertEquals(at(next, 9, 25), o.exitTime)
    }

    @Test fun passingT1MakesT1TheTrailingStop() {
        // Passes T1 (5060) at bar 20, then falls back to 5060 at bar 50: exits at T1, not the original stop.
        val c = session(day, 5065.0, mapOf(
            bar(day, 0, 5065.0, 5065.0, 5005.0, 5040.0),
            bar(day, 50, 5065.0, 5066.0, 5040.0, 5045.0),
        ))
        val o = SignalScorer.score(long(), c)
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.TRAIL_T1, o.reason); assertEquals(p("5060"), o.exitPrice)
        assertEquals(p("7500"), o.gross) // entry 5010, (5060 - 5010) × 150
    }

    /** Audit H2: the expired contract has no bars after expiry, so the date must come from the clock. */
    @Test fun openTradeClosesAtExpiryEvenWithoutLaterBars() {
        val exp = LocalDate.of(2026, 12, 29)
        val c = session(day, 5005.0) + session(exp, 5030.0)
        assertIs<Outcome.Live>(SignalScorer.score(long(), c, asOf = at(exp, 16, 0)))
        val o = SignalScorer.score(long(), c, asOf = at(exp.plusDays(1), 8, 0))
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.EXPIRY, o.reason); assertEquals(p("5030"), o.exitPrice)
        assertEquals(at(exp, 15, 29), o.exitTime)
    }

    /** Review 2026-12-26: an idea never entered before its contract ended waited for good and blocked every later one. */
    @Test fun ideaStillWaitingWhenItsContractEndsExpires() {
        val exp = LocalDate.of(2026, 12, 29)
        assertIs<Outcome.Waiting>(SignalScorer.score(long(), emptyList(), asOf = at(exp, 16, 0)))
        assertIs<Outcome.Expired>(SignalScorer.score(long(), emptyList(), asOf = at(exp.plusDays(1), 8, 0)))
    }

    @Test fun touchingT1WithoutPassingDoesNotTrail() {
        val c = session(day, 5005.0, mapOf(bar(day, 20, 5005.0, 5060.0, 5005.0, 5050.0), bar(day, 50, 5050.0, 5050.0, 5040.0, 5045.0)))
        assertIs<Outcome.Live>(SignalScorer.score(long(), c))
    }

    @Test fun openTradeClosesAtLastBarOnExpiryDay() {
        val exp = LocalDate.of(2026, 12, 29)
        val c = session(day, 5005.0) + session(exp, 5030.0) + session(exp.plusDays(1), 5030.0)
        val o = SignalScorer.score(long(), c)
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.EXPIRY, o.reason); assertEquals(p("5030"), o.exitPrice)
        assertEquals(at(exp, 15, 29), o.exitTime)
    }

    @Test fun entryNotAllowedAfterCutoff() {
        val c = session(day, 5050.0, mapOf(bar(day, 366, 5050.0, 5050.0, 5005.0, 5005.0)))
        assertEquals(Outcome.Expired, SignalScorer.score(long(), c))
    }

    @Test fun sparseCandlesAreUnscored() {
        val c = session(day, 5005.0, mapOf(bar(day, 300, 5005.0, 5005.0, 4940.0, 4945.0)), drop = (100 until 200).toSet())
        assertIs<Outcome.Unscored>(SignalScorer.score(long(), c))
    }

    @Test fun neverReachedZoneExpiresAndPartialDayWaits() {
        assertEquals(Outcome.Expired, SignalScorer.score(long(), session(day, 5050.0)))
        assertEquals(Outcome.Waiting, SignalScorer.score(long(), session(day, 5050.0).take(60)))
        assertIs<Outcome.Live>(SignalScorer.score(long(), session(day, 5005.0).take(60)))
    }

    @Test fun openBeyondStopInvalidates() {
        assertIs<Outcome.Invalidated>(SignalScorer.score(long(), session(day, 4900.0)))
    }

    @Test fun shortsAreOffInV30() {
        val s = Signal(2, fut, Direction.SHORT, p("5000"), p("5010"), p("5060"), p("4950"), p("4900"), Validity.INTRADAY,
            SignalSource.PRE_MARKET, at(day, 8, 45), RuleVersion.V3_0)
        assertIs<Outcome.NotTaken>(SignalScorer.score(s, session(day, 5005.0)))
    }

    @Test fun costsReduceNetAndR() {
        val c = session(day, 5005.0, mapOf(bar(day, 30, 5005.0, 5101.0, 5005.0, 5090.0)))
        val o = SignalScorer.score(long(), c, costPerTrade = p("250"))
        assertIs<Outcome.Closed>(o)
        assertEquals(p("14000"), o.net)
        assertEquals(14000.0 / (55 * 150), o.r, 1e-9)
    }

    @Test fun oneActiveSignalPerUnderlying() {
        val a = long()
        val b = a.copy(id = 2, issuedAt = at(day, 10, 0), source = SignalSource.LIVE)
        val c = session(day, 5005.0)
        val res = SignalLedger.resolve(listOf(b, a), emptyMap()) { SignalScorer.score(it, c) }
        assertIs<Outcome.Live>(res[0].outcome)
        assertIs<Outcome.NotTaken>(res[1].outcome)
    }

    @Test fun lockedResultsAreNeverRescored() {
        val a = long()
        val locked = Outcome.Closed(at(day, 9, 15), p("5005"), at(day, 15, 20), p("5005"), ExitReason.STOP, Paise.ZERO, Paise.ZERO, 0.0, 1.0)
        val res = SignalLedger.resolve(listOf(a), mapOf(1L to locked)) { error("must not score a locked signal") }
        assertEquals(locked, res.single().outcome)
    }

    @Test fun scorecardWilsonProfitFactorDrawdown() {
        fun closed(net: Long, h: Int) = ScoredSignal(long(), Outcome.Closed(at(day, 9, 15), p("5005"), at(day, h, 0), p("5005"),
            ExitReason.STOP, Paise(net), Paise(net), net / 1000.0, 1.0))
        val sc = Scorecard.of(listOf(closed(3000, 10), closed(-1000, 11), closed(-2000, 12), closed(4000, 13)))
        assertEquals(4, sc.trades); assertEquals(2, sc.wins)
        assertEquals(7000.0 / 3000.0, sc.profitFactor!!, 1e-9)
        assertEquals(Paise(3000), sc.maxDrawdown)
        assertTrue(sc.winRateLow!! < 0.5 && sc.winRateHigh!! > 0.5)
        val (lo, hi) = Scorecard.wilson(2, 4)
        assertEquals(0.150, lo!!, 0.001); assertEquals(0.850, hi!!, 0.001)
    }

    @Test fun boughtPutUsesFutureLevelsAndOptionPrices() {
        val pe = Instrument("HAL", InstrumentType.PUT, LocalDate.of(2026, 12, 29), p("5000"), 150)
        // Short view on the future: zone 4990–5000, stop 5050, T1 4940, T2 4900.
        val s = Signal(3, pe, Direction.LONG, p("4990"), p("5000"), p("5050"), p("4940"), p("4900"), Validity.INTRADAY,
            SignalSource.PRE_MARKET, at(day, 8, 45), RuleVersion.V3_0, levelsOn = fut, levelSide = Direction.SHORT)
        val futBars = session(day, 4995.0, mapOf(bar(day, 60, 4995.0, 4995.0, 4899.0, 4900.0)))
        val optBars = session(day, 100.0, mapOf(bar(day, 60, 100.0, 150.0, 100.0, 148.0)))
        val o = SignalScorer.score(s, futBars, optionBars = optBars)
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.TARGET2, o.reason)
        assertEquals(p("100"), o.entryPrice); assertEquals(p("148"), o.exitPrice)
        assertEquals(p("7200"), o.gross) // (148 - 100) × 150
        assertEquals(7200.0 / 15000.0, o.r, 1e-9) // risk = premium paid
    }

    @Test fun optionWithoutBarsIsUnscored() {
        val ce = Instrument("HAL", InstrumentType.CALL, LocalDate.of(2026, 12, 29), p("5000"), 150)
        val s = long().copy(id = 4, instrument = ce, levelsOn = fut, levelSide = Direction.LONG)
        val futBars = session(day, 5005.0, mapOf(bar(day, 30, 5005.0, 5005.0, 4940.0, 4945.0)))
        assertIs<Outcome.Unscored>(SignalScorer.score(s, futBars))
    }

    @Test fun futuresAndOptionSignalsDoNotBlockEachOther() {
        val ce = Instrument("HAL", InstrumentType.CALL, LocalDate.of(2026, 12, 29), p("5000"), 150)
        val f = long()
        val o = long().copy(id = 2, instrument = ce, levelsOn = fut, levelSide = Direction.LONG)
        val res = SignalLedger.resolve(listOf(f, o), emptyMap()) { Outcome.Waiting }
        assertTrue(res.none { it.outcome is Outcome.NotTaken })
    }
}
