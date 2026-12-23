package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Stress test 2026-12-23: the 60-idea gate counted the future, the option and the post-market copy of one setup separately. */
class PaperTestTest {
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private val ce = Instrument("HAL", InstrumentType.CALL, LocalDate.of(2026, 12, 29), Paise.of("4500"), lotSize = 150)
    private val d0 = LocalDate.of(2026, 10, 1)

    private fun idea(inst: Instrument, src: SignalSource, day: LocalDate, net: Long?): ScoredSignal {
        val t = day.atTime(8, 45).atZone(SignalScorer.IST).toInstant()
        val s = Signal(1, inst, Direction.LONG, Paise.of("100"), Paise.of("101"), Paise.of("95"), Paise.of("105"), Paise.of("110"),
            Validity.INTRADAY, src, t, RuleVersion.V3_1)
        return ScoredSignal(s, if (net == null) Outcome.Waiting else
            Outcome.Closed(t, Paise(10_000), t, Paise(10_000 + net), ExitReason.TARGET2, Paise(net), Paise(net), 1.0, 1.0))
    }

    @Test fun oneSetupCountsOnceAndTheFutureIsUsed() {
        val p = PaperTest.of(listOf(
            idea(ce, SignalSource.PRE_MARKET, d0, 900), idea(fut, SignalSource.PRE_MARKET, d0, 300),
            idea(fut, SignalSource.POST_MARKET_DRAFT, d0, 300), idea(fut, SignalSource.LIVE, d0, 700),
        ))
        assertEquals(1, p.days)
        assertEquals(Paise(300), p.net)
    }

    @Test fun theOptionCountsWhenTheFutureDidNotTradeAndOpenIdeasDoNot() {
        val p = PaperTest.of(listOf(
            idea(fut, SignalSource.PRE_MARKET, d0, null), idea(ce, SignalSource.PRE_MARKET, d0, -500),
            idea(fut, SignalSource.PRE_MARKET, d0.plusDays(1), null),
        ))
        assertEquals(1, p.days)
        assertEquals(Paise(-500), p.average)
        assertNull(PaperTest.of(emptyList()).average)
    }

    @Test fun theRangeNeedsTenIdeasAndUsesStudentT() {
        val nets = (1..10).map { it * 100L }
        fun of(n: Int) = PaperTest.of(nets.take(n).mapIndexed { i, x -> idea(fut, SignalSource.PRE_MARKET, d0.plusDays(i.toLong()), x) })
        assertNull(of(9).averageLow)
        // Mean 550, sd 302.77, t(9) = 2.262: 550 ± 216.6.
        assertEquals(550L, of(10).average!!.value)
        assertEquals(550 - 216.6, of(10).averageLow!!.value.toDouble(), 1.0)
        assertEquals(550 + 216.6, of(10).averageHigh!!.value.toDouble(), 1.0)
        assertEquals(2.001, PaperTest.t95(59), 0.002)
    }
}
