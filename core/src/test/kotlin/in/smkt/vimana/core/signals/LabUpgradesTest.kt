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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LabUpgradesTest {
    private val today = LocalDate.of(2026, 12, 13)
    private val day = LocalDate.of(2026, 12, 10)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private fun p(r: String) = Paise.of(r)
    private fun at(d: LocalDate, h: Int, m: Int): Instant = d.atTime(LocalTime.of(h, m)).atZone(SignalScorer.IST).toInstant()
    private val sig = Signal(1, fut, Direction.LONG, p("5000"), p("5010"), p("4950"), p("5060"), p("5100"), Validity.INTRADAY,
        SignalSource.PRE_MARKET, at(day, 8, 45), RuleVersion.V3_1)

    @Test fun customRangeChecks() {
        fun bad(f: String, t: String) = assertIs<LabRangeCheck.Invalid>(LabRange.check(f, t, today)).message
        assertTrue(bad("", "2026-12-01").contains("both dates"))
        assertTrue(bad("2026-02-30", "2026-12-01").contains("Start date is not a valid"))
        assertTrue(bad("2026-01-01", "12/01/2026").contains("End date is not a valid"))
        assertTrue(bad("2026-12-05", "2026-12-01").contains("after the end"))
        assertTrue(bad("2026-12-01", "2026-12-20").contains("future"))
        assertTrue(bad("2025-11-01", "2026-12-10").contains("400"))
        val ok = assertIs<LabRangeCheck.Ok>(LabRange.check(" 2025-11-10 ", "2026-12-13", today)).window // 399 days
        assertEquals(LocalDate.of(2025, 11, 10), ok.from)
        assertIs<LabRangeCheck.Ok>(LabRange.check("2025-11-08", "2026-12-12", today)) // exactly 400 days, both ends included
        assertIs<LabRangeCheck.Invalid>(LabRange.check("2025-11-07", "2026-12-12", today)) // 401 days
    }

    @Test fun thirtyMinuteBarsScoreWithTheirOwnCompleteness() {
        val bars = (0 until 13).map { i -> Candle(at(day, 9, 15).plusSeconds(1800L * i), 5005.0, 5005.0, 5005.0, 5005.0, 100) }
            .toMutableList()
        bars[4] = bars[4].copy(high = 5100.05)
        val o = SignalScorer.score(sig, bars, barMinutes = 30)
        assertIs<Outcome.Closed>(o)
        assertEquals(ExitReason.TARGET2, o.reason)
        assertEquals(1.0, o.completeness, 1e-9)
        // Read as 1-minute bars the same data is far from complete, so it is not scored.
        assertIs<Outcome.Unscored>(SignalScorer.score(sig, bars))
    }

    @Test fun dailyBarStopAndTargetInOneBarIsAmbiguousUnderV31() {
        val entry = Candle(at(day, 9, 15), 5005.0, 5006.0, 5004.0, 5005.0, 100)
        val both = Candle(at(day.plusDays(1), 9, 15), 5005.0, 5200.0, 4900.0, 5000.0, 100)
        val s = sig.copy(validity = Validity.NEXT_SESSION)
        assertIs<Outcome.Ambiguous>(SignalScorer.score(s, listOf(entry, both), barMinutes = SignalScorer.DAILY_BAR))
    }

    @Test fun equityCurveDrawdownAndExpectancy() {
        fun closed(id: Long, minute: Long, net: String): ScoredSignal {
            val t = at(day, 10, 0).plusSeconds(60 * minute)
            val n = p(net)
            return ScoredSignal(sig.copy(id = id), Outcome.Closed(t, p("5000"), t, p("5000"), ExitReason.STOP, n, n, 0.0, 1.0, null, null,
                CostModel.flat(Paise.ZERO).costs(p("5000"), p("5000"), 150, false, day)))
        }
        val items = listOf(closed(1, 0, "1000"), closed(2, 1, "-3000"), closed(3, 2, "500"), ScoredSignal(sig.copy(id = 4), Outcome.Expired))
        val e = EquityCurve.of(items)
        assertEquals(listOf(p("1000"), p("-2000"), p("-1500")), e.map { it.cumulative })
        assertEquals(listOf(Paise.ZERO, p("3000"), p("2500")), e.map { it.drawdown })
        assertEquals(p("-500"), EquityCurve.expectancy(items))
        assertNull(EquityCurve.expectancy(emptyList()))
    }

    @Test fun manualCsvKeepsGoodRowsAndReportsBadOnes() {
        val csv = """
            date,instrument,expiry,strike,entry_low,entry_high,stop,target1,target2,validity,note
            2026-12-10,FUT,2026-12-29,,5000,5010,4950,5060,5100,,breakout
            2026-12-11,PE,2026-12-29,5000,4990,5000,5040,4950,4900,NEXT,lower high
            2026-12-11,CE,2026-12-29,,5000,5010,4950,5060,5100,,no strike
            2026-12-20,FUT,2026-12-29,,5000,5010,4950,5060,5100,,future date
            2026-12-11,FUT,2026-12-29,,5000,5010,5020,5060,5100,,stop above
            2026-12-11,XYZ,2026-12-29,,5000,5010,4950,5060,5100,,
        """.trimIndent()
        val r = ManualIdeas.parseCsv(csv, "HAL", 150, today, at(today, 10, 0), RuleVersion.V3_1)
        assertEquals(2, r.signals.size)
        assertEquals(4, r.errors.size)
        assertTrue(r.errors[0].startsWith("Line 4"))
        val f = r.signals[0]
        assertEquals(SignalSource.MANUAL, f.source)
        assertEquals(at(day, 8, 45), f.issuedAt)
        val pe = r.signals[1]
        assertEquals(InstrumentType.PUT, pe.instrument.type)
        assertEquals(Direction.SHORT, pe.levelSide)
        assertEquals(Validity.NEXT_SESSION, pe.validity)
        assertEquals(fut.key, pe.levelsOn?.key)
        assertEquals(listOf("Missing columns: target2"),
            ManualIdeas.parseCsv("date,instrument,expiry,strike,entry_low,entry_high,stop,target1\n", "HAL", 150, today, Instant.EPOCH, RuleVersion.V3_1).errors)
    }

    @Test fun manualFuturesShortIsNotPossibleAndTodayUsesNow() {
        val now = at(today, 11, 5)
        val i = ManualIdea(today, InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), null, p("5000"), p("5010"), p("4950"), p("5060"), p("5100"))
        assertEquals(now, ManualIdeas.build(i, "HAL", 150, today, now, RuleVersion.V3_1).getOrThrow().issuedAt)
        val shortLevels = i.copy(stop = p("5050"), target1 = p("4950"), target2 = p("4900"))
        assertTrue(ManualIdeas.build(shortLevels, "HAL", 150, today, now, RuleVersion.V3_1).isFailure)
    }
}
