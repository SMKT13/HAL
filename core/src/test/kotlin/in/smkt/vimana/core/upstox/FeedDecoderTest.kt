package `in`.smkt.vimana.core.upstox

import kotlin.test.*

class FeedDecoderTest {
    private fun ltpc(ltp: Double, ltt: Long, cp: Double) = ProtoWriter().double(1, ltp).int(2, ltt).int(3, 25).double(4, cp).build()
    private fun entry(key: String, feed: ByteArray) = ProtoWriter().string(1, key).bytes(2, feed).build()

    @Test fun ltpcModeFeed() {
        val msg = ProtoWriter()
            .int(1, 1)
            .bytes(2, entry("NSE_EQ|INE066F01020", ProtoWriter().bytes(1, ltpc(5484.5, 1797152400000, 5475.0)).int(4, 0).build()))
            .bytes(2, entry("NSE_INDEX|Nifty 50", ProtoWriter().bytes(1, ltpc(25921.8, 1797152400500, 25719.45)).build()))
            .int(3, 1797152401000)
            .build()
        val r = FeedDecoder.decode(msg)
        assertEquals(FeedDecoder.Type.LIVE, r.type)
        assertEquals(1797152401000, r.currentTs)
        val hal = r.ticks.getValue("NSE_EQ|INE066F01020")
        assertEquals(5484.5, hal.ltp); assertEquals(1797152400000, hal.lastTradeMillis); assertEquals(5475.0, hal.previousClose)
        assertEquals(25921.8, r.ticks.getValue("NSE_INDEX|Nifty 50").ltp)
    }

    @Test fun fullFeedWithOpenInterestAndUnknownFields() {
        val marketFF = ProtoWriter().bytes(1, ltpc(5490.0, 1L, 5480.0)).double(5, 5470.0).double(7, 9_000.0).int(99, 7).build()
        val full = ProtoWriter().bytes(1, marketFF).build()
        val msg = ProtoWriter().int(1, 0).bytes(2, entry("NSE_FO|12345", ProtoWriter().bytes(2, full).int(4, 1).build())).build()
        val t = FeedDecoder.decode(msg).ticks.getValue("NSE_FO|12345")
        assertEquals(5490.0, t.ltp); assertEquals(9000.0, t.oi)
    }

    @Test fun heartbeatAndMarketInfoHaveNoTicks() {
        val r = FeedDecoder.decode(ProtoWriter().int(1, 2).bytes(4, ProtoWriter().string(2, "x").build()).int(3, 5).build())
        assertEquals(FeedDecoder.Type.MARKET_INFO, r.type)
        assertTrue(r.ticks.isEmpty())
    }

    @Test fun marketInfoSegmentStatus() {
        val entry = ProtoWriter().string(1, "NSE_EQ").int(2, 2).build()
        val entry2 = ProtoWriter().string(1, "NSE_FO").int(2, 3).build()
        val msg = ProtoWriter().int(1, 2).bytes(4, ProtoWriter().bytes(1, entry).bytes(1, entry2).build()).build()
        val r = FeedDecoder.decode(msg)
        assertEquals(mapOf("NSE_EQ" to "NORMAL_OPEN", "NSE_FO" to "NORMAL_CLOSE"), r.segmentStatus)
    }

    @Test fun zeroPriceIsUnavailable() {
        val msg = ProtoWriter().int(1, 1).bytes(2, entry("K", ProtoWriter().bytes(1, ltpc(0.0, 0, 0.0)).build())).build()
        assertNull(FeedDecoder.decode(msg).ticks.getValue("K").ltp)
    }

    @Test fun truncatedInputThrows() {
        val msg = ProtoWriter().int(1, 1).bytes(2, entry("K", ProtoWriter().bytes(1, ltpc(1.0, 1, 1.0)).build())).build()
        assertFailsWith<IllegalArgumentException> { FeedDecoder.decode(msg.copyOf(msg.size - 3)) }
    }

    @Test fun subscribeMessage() {
        assertEquals("""{"guid":"g1","method":"sub","data":{"mode":"ltpc","instrumentKeys":["NSE_EQ|X","NSE_INDEX|Nifty 50"]}}""",
            String(FeedDecoder.subscribe("g1", listOf("NSE_EQ|X", "NSE_INDEX|Nifty 50"))))
    }

    /** Audit H3: an unknown field with a negative length used to move the reader backwards forever. */
    @Test fun negativeLengthInUnknownFieldIsRejected() {
        val tag = (9 shl 3) or 2
        val minusOne = ByteArray(9) { 0xFF.toByte() } + byteArrayOf(0x01)
        assertFailsWith<IllegalArgumentException> { FeedDecoder.decode(byteArrayOf(tag.toByte()) + minusOne) }
        // Oversized length is rejected too.
        assertFailsWith<IllegalArgumentException> { FeedDecoder.decode(byteArrayOf(tag.toByte(), 0x7F)) }
    }
}
