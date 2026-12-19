package `in`.smkt.vimana

import `in`.smkt.vimana.core.analysis.EventStudy
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.analysis.VersusIndex
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.ask.AskHistory
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AskHistoryTest {
    @Test fun historyFactsComeFromTheEnginesValues() {
        val days = generateSequence(LocalDate.of(2024, 1, 2)) { it.plusDays(1) }.filter { it.dayOfWeek.value <= 5 }.take(300).toList()
        val closes = days.indices.map { i -> if (i < 150) 100.0 + i * 100.0 / 149 else 200.0 - (i - 149) * 50.0 / 150 }
        val h = PriceHistory.of(days.zip(closes) { d, c -> Candle(d.atStartOfDay(IST).toInstant(), c, c, c, c, 1) }, IST)!!
        val vs = VersusIndex.of(h.bars, h.bars.mapIndexed { i, b -> b.copy(close = 20_000.0 + (i % 5) * 300.0) })
        val lines = AskHistory.lines(h, MoveRanges.of(h), vs, EventStudy.of(h))
        assertTrue(lines.any { it.startsWith("Closing high ₹200.00 on ${h.closingHighDate}") })
        assertTrue(lines.any { it.startsWith("Fall of −25.00% from") && it.endsWith("not yet back to the high") })
        assertTrue(lines.any { it.startsWith("Last year against Nifty 50") && "beta" in it })
        assertTrue(lines.any { it.startsWith("Heavy-volume days") })
    }
}
