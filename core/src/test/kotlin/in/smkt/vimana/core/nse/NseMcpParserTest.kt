package `in`.smkt.vimana.core.nse

import `in`.smkt.vimana.core.money.Paise
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.*

/** Payloads captured from mcp.nseindia.in on 2026-12-11. */
class NseMcpParserTest {
    private fun wrap(inner: String) = """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":${kotlinx.serialization.json.JsonPrimitive(inner)}}],"isError":false}}"""

    @Test fun stockQuote() {
        val q = NseMcpParser.stockQuote(wrap("""{"updatedAt":"2026-12-11T12:31:26.808480336Z","stock":{"type":"CM","symbol":"HAL","series":"EQ","openPrice":5471.0,"highPrice":5512.0,"lowPrice":5425.0,"preClosePrice":5475.0,"lastTradedPrice":5484.5,"change":9.5,"perChange":0.17,"volume":573993,"latestTimestamp":"2026-12-11 16:00:28"}}"""))!!
        assertEquals(Paise.of("5484.50"), q.last)
        assertEquals(Paise.of("5475"), q.previousClose)
        assertEquals(573993L, q.volume)
        assertEquals(java.time.LocalDateTime.of(2026, 12, 11, 16, 0, 28).atZone(ZoneId.of("Asia/Kolkata")).toInstant(), q.time)
    }

    @Test fun sseWrappedIndexQuote() {
        val body = "event: message\ndata: " + wrap("""{"nseTimestamp":"11-Dec-2026 15:40:00","updatedAt":"2026-12-11T12:31:36Z","index":{"indexName":"NIFTY 50","last":25921.8,"previousClose":25719.45,"timeVal":"11-Dec-2026 15:49"}}""") + "\n\n"
        val q = NseMcpParser.indexQuote(body)!!
        assertEquals(Paise.of("25921.80"), q.last)
        assertEquals(Paise.of("25719.45"), q.previousClose)
    }

    @Test fun zeroPriceIsUnavailable() {
        assertNull(NseMcpParser.stockQuote(wrap("""{"stock":{"symbol":"HAL","lastTradedPrice":0.0}}""")))
    }

    @Test fun toolErrorThrows() {
        val body = """{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"Symbol not found"}],"isError":true}}"""
        val e = assertFailsWith<NseMcpException> { NseMcpParser.stockQuote(body) }
        assertContains(e.message!!, "Symbol not found")
    }

    @Test fun historyOldestFirstAndDropsBadRows() {
        val h = NseMcpParser.history(wrap("""{"symbol":"HAL","data":[
            {"series":"EQ","open":4962.0,"high":5017.9,"low":4736.6,"close":4843.4,"volume":2596682,"date":"2026-11-12"},
            {"series":"EQ","open":4999.0,"high":5055.0,"low":4921.1,"close":4949.0,"volume":843514,"date":"2026-11-11"},
            {"series":"EQ","open":4999.0,"high":4000.0,"low":4921.1,"close":4949.0,"volume":1,"date":"2026-11-10"},
            {"series":"BE","open":1,"high":1,"low":1,"close":1,"volume":1,"date":"2026-11-09"}],"next_end_date":"2026-11-10"}"""))
        assertEquals(2, h.candles.size)
        assertTrue(h.candles[0].time < h.candles[1].time)
        assertEquals(4843.4, h.candles[1].close)
        assertEquals(LocalDate.of(2026, 11, 10), h.nextEndDate)
    }
}
