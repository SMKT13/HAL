package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Black76
import `in`.smkt.vimana.core.risk.StressTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GreeksRolloverTest {
    private val rollDay = LocalDate.of(2026, 12, 26)
    private val dec = LocalDate.of(2026, 12, 29)
    private val jan = LocalDate.of(2027, 1, 28)
    private val d1 = LocalDate.of(2026, 12, 1)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, dec, lotSize = 150)
    private val call = Instrument("HAL", InstrumentType.CALL, dec, Paise.of("4800"), 150)
    private fun t(id: Long, i: Instrument, side: Side, q: Int, px: String) = Transaction(id, i, side, q, Paise.of(px), d1, Paise.ZERO)

    @Test fun sensitivitiesMatchFiniteDifferencesOfPrice() {
        val f = 4800.0; val k = 4900.0; val y = 28 / 365.0; val v = 0.32
        val s = Black76.sensitivities(f, k, y, v)
        fun c(ff: Double = f, yy: Double = y, vv: Double = v) = Black76.price(true, ff, k, yy, vv, 0.0)
        val h = 1.0
        assertEquals((c(f + h) - 2 * c() + c(f - h)) / (h * h), s.gamma, 1e-5)
        assertEquals((c(vv = v + 0.0001) - c(vv = v - 0.0001)) / 0.0002 / 100, s.vegaPerPoint, 1e-4)
        assertEquals((c(yy = y - 1 / 365.0) - c()), s.thetaPerDay, 0.05) // one day of decay
        assertEquals(Black76.Sensitivities(0.0, 0.0, 0.0), Black76.sensitivities(f, k, 0.0, v))
    }

    @Test fun legGreeksScaleWithSignedQuantity() {
        val short = AccountingEngine().process(listOf(t(1, call, Side.SELL, 300, "90"))).openPositions.single()
        val v = LegView.of(short, Paise.of("95"), setOf("MANUAL"), Paise.of("4800"), 0.30, d1)
        val unit = Black76.sensitivities(4800.0, 4800.0, StressTest.yearsTo(call.expiry!!, d1), 0.30)
        assertEquals(unit.gamma * -300, v.gamma!!, 1e-9)
        assertTrue(v.theta!! > 0, "a short option earns theta")
        assertTrue(v.greeksFormula.startsWith("Black-76"))
        val f = LegView.of(AccountingEngine().process(listOf(t(1, fut, Side.BUY, 150, "4800"))).openPositions.single(),
            Paise.of("4800"), emptySet(), null, null, d1)
        assertEquals(0.0, f.gamma); assertEquals(0.0, f.theta); assertEquals(0.0, f.vega)
        val noIv = LegView.of(short, Paise.of("95"), emptySet(), Paise.of("4800"), null, d1)
        assertNull(noIv.gamma); assertTrue(noIv.greeksFormula.startsWith("Unavailable"))
    }

    @Test fun rolloverClosesAllAndOpensSameDirectionInLaterExpiry() {
        val long = AccountingEngine().process(listOf(t(1, fut, Side.BUY, 300, "4800"))).openPositions.single()
        val r = assertIs<Rollover.Result.Ok>(Rollover.plan(long, "2026-12-26", jan, "4850", "4880", today = rollDay))
        assertEquals(Side.SELL, r.close.side); assertEquals(300, r.close.quantity); assertEquals(dec, r.close.instrument.expiry)
        assertEquals(Side.BUY, r.open.side); assertEquals(300, r.open.quantity); assertEquals(jan, r.open.instrument.expiry)
        assertEquals(Paise.of("4880"), r.open.price)
        val shortCall = AccountingEngine().process(listOf(t(1, call, Side.SELL, 150, "90"))).openPositions.single()
        val s = assertIs<Rollover.Result.Ok>(Rollover.plan(shortCall, "2026-12-26", jan, "40", "120", today = rollDay))
        assertEquals(Side.BUY, s.close.side); assertEquals(Side.SELL, s.open.side); assertEquals(Paise.of("4800"), s.open.instrument.strike)
    }

    @Test fun rolloverRejectsBadInput() {
        val long = AccountingEngine().process(listOf(t(1, fut, Side.BUY, 150, "4800"))).openPositions.single()
        assertIs<Rollover.Result.Invalid>(Rollover.plan(long, "2026-12-26", dec, "4850", "4880", today = rollDay))       // same expiry
        assertIs<Rollover.Result.Invalid>(Rollover.plan(long, "2026-12-26", null, "4850", "4880", today = rollDay))
        val bad = assertIs<Rollover.Result.Invalid>(Rollover.plan(long, "2026-12-26", jan, "", "4880", today = rollDay))   // close price missing
        assertTrue(bad.errors.isNotEmpty())
    }

    @Test fun mtmHistoryKeepsOnlyThirtyDaysAndNeverFillsGaps() {
        val today = LocalDate.of(2026, 12, 13)
        val rows = listOf(
            DailyMtm(today.minusDays(40), Paise.of("100"), null),
            DailyMtm(today.minusDays(29), Paise.of("-500"), null),
            DailyMtm(today, Paise.of("800"), Paise.of("-10000")),
            DailyMtm(today.minusDays(3), Paise.of("200"), null),
        )
        val last = MtmHistory.last30(rows, today)
        assertEquals(listOf(today.minusDays(29), today.minusDays(3), today), last.map { it.day })
        val (sum, best, worst) = MtmHistory.stats(last)
        assertEquals(Paise.of("500"), sum); assertEquals(Paise.of("800"), best); assertEquals(Paise.of("-500"), worst)
    }

    /** Review 2026-12-17, finding 7: the new contract uses its own lot size when NSE has revised it. */
    @Test fun rolloverUsesTheLaterExpirysLotSize() {
        val long = AccountingEngine().process(listOf(t(1, fut, Side.BUY, 300, "4800"))).openPositions.single()
        val ok = assertIs<Rollover.Result.Ok>(Rollover.plan(long, "2026-12-26", jan, "4850", "4880", nextLotSize = 100, today = rollDay))
        assertEquals(150, ok.close.instrument.lotSize)
        assertEquals(100, ok.open.instrument.lotSize)
        assertEquals(300, ok.open.quantity)
        // 300 is not a whole number of lots of 400: the roll is refused rather than saved with a wrong lot size.
        assertIs<Rollover.Result.Invalid>(Rollover.plan(long, "2026-12-26", jan, "4850", "4880", nextLotSize = 400, today = rollDay))
    }
}
