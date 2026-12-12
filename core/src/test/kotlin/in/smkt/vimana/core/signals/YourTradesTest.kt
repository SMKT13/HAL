package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class YourTradesTest {
    private val t0 = Instant.parse("2026-12-10T04:00:00Z")
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private val ce = Instrument("HAL", InstrumentType.CALL, LocalDate.of(2026, 12, 29), Paise.of("5000"), 150)
    private fun p(r: String) = Paise.of(r)
    private val sig = Signal(1, fut, Direction.LONG, p("5000"), p("5010"), p("4950"), p("5060"), p("5100"), Validity.INTRADAY,
        SignalSource.PRE_MARKET, t0, RuleVersion.V3_0)

    @Test fun futuresTradeNetAndR() {
        val o = YourTrades.outcome(sig, YourTrade(1, t0, p("5008"), 150, t0.plusSeconds(3600), p("5060"), p("200")))
        assertIs<Outcome.Closed>(o)
        assertEquals(p("7800"), o.gross) // 52 × 150
        assertEquals(p("7600"), o.net)
        assertEquals(7600.0 / (58 * 150), o.r, 1e-9)
    }

    @Test fun optionRiskIsPremiumAndOpenTradeIsLive() {
        val opt = sig.copy(id = 2, instrument = ce, levelsOn = fut, levelSide = Direction.LONG)
        val o = YourTrades.outcome(opt, YourTrade(2, t0, p("100"), 150, t0.plusSeconds(60), p("80"), Paise.ZERO))
        assertIs<Outcome.Closed>(o); assertEquals(p("-3000"), o.net); assertEquals(-0.2, o.r, 1e-9)
        assertIs<Outcome.Live>(YourTrades.outcome(opt, YourTrade(2, t0, p("100"), 150, null, null, Paise.ZERO)))
    }

    @Test fun gapComparesOnlySignalsBothClosed() {
        fun closed(id: Long, net: Long) = ScoredSignal(sig.copy(id = id), Outcome.Closed(t0, p("1"), t0, p("1"), ExitReason.STOP, Paise(net), Paise(net), 0.0, 1.0))
        val model = listOf(closed(1, 5000), closed(2, -1000), closed(3, 900))
        val yours = listOf(closed(1, 3000), closed(2, -2500))
        assertEquals(Paise(-3500), YourTrades.gap(model, yours))
    }

    @Test fun rejectsExitBeforeEntryOrHalfAnExit() {
        assertFailsWith<IllegalArgumentException> { YourTrade(1, t0, p("5000"), 150, t0.minusSeconds(1), p("5010"), Paise.ZERO) }
        assertFailsWith<IllegalArgumentException> { YourTrade(1, t0, p("5000"), 150, null, p("5010"), Paise.ZERO) }
    }
}
