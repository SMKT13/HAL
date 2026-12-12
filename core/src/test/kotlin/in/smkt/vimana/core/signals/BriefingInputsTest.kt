package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.upstox.UpstoxParser
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BriefingInputsTest {
    private val t0 = Instant.parse("2026-09-01T03:45:00Z")
    private fun bars(n: Int) = (0 until n).map { i ->
        val c = 4000.0 + i
        Candle(t0.plusSeconds(86_400L * i), c - 1, c + 5, c - 5, c, 1000)
    }

    @Test fun indicatorsAndPivotsFromDailyBars() {
        val b = BriefingInputs.build(bars(70), null, 0.42, null, mapOf("BEL" to 1.0, "BDL" to -0.5, "MAZDOCK" to null), null, null, emptyList())
        fun v(l: String) = b.items.single { it.label == l }.value
        assertEquals("4059.50", v("SMA 20"))  // mean of closes 4050..4069
        assertEquals("4044.50", v("SMA 50"))  // mean of 4020..4069
        assertEquals("100", v("RSI 14"))      // closes only rise
        assertEquals("10.00", v("ATR 14"))    // each true range = high − low = 10
        assertEquals("4069.00", v("Pivot"))   // (4074 + 4064 + 4069) / 3
        assertEquals("+0.42%", v("NIFTY 50"))
        assertEquals(1, b.peersUp); assertEquals(2, b.peersKnown)
        assertNull(v("PCR (OI)")) // no chain: unavailable, never guessed
        assertEquals("None", v("Your open positions"))
        assertTrue(b.items.all { it.formula.isNotBlank() })
        assertEquals("NIFTY +0.42%; peers 1/2 up; RSI 100", b.rationale())
    }

    @Test fun tooFewBarsLeaveIndicatorsUnavailable() {
        val b = BriefingInputs.build(bars(10), null, null, null, emptyMap(), null, null, emptyList())
        assertNull(b.items.single { it.label == "SMA 20" }.value)
        assertNull(b.items.single { it.label == "ATR 14" }.value)
        assertNull(b.items.single { it.label == "Defence peers" }.value)
    }

    @Test fun holidaysKeepOnlyTradingClosuresOfFno() {
        val body = """{"status":"success","data":[
            {"date":"2026-12-25","description":"Christmas","holiday_type":"TRADING_HOLIDAY","closed_exchanges":["NSE","NFO","BSE"],"open_exchanges":[]},
            {"date":"2026-11-09","description":"Diwali","holiday_type":"SPECIAL_TIMING","closed_exchanges":[],"open_exchanges":[{"exchange":"NSE","start_time":1,"end_time":2}]},
            {"date":"2026-04-01","description":"Bank closing","holiday_type":"SETTLEMENT_HOLIDAY","closed_exchanges":["NSE"],"open_exchanges":[]},
            {"date":"2026-03-03","description":"MCX only","holiday_type":"TRADING_HOLIDAY","closed_exchanges":["MCX"],"open_exchanges":[]}
        ]}"""
        assertEquals(mapOf(LocalDate.of(2026, 12, 25) to "Christmas"), UpstoxParser.holidays(body))
    }
}
