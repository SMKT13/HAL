package `in`.smkt.vimana.core.upstox

import `in`.smkt.vimana.core.money.Paise
import java.time.Instant
import java.time.LocalDate
import kotlin.test.*

/** Payloads follow the documented Upstox response shapes. */
class UpstoxParserTest {
    @Test fun quotes() {
        val body = """{"status":"success","data":{"NSE_EQ:HAL":{"ohlc":{"open":4800,"high":4850,"low":4780,"close":4790.5,"volume":10,"ts":1},
            "timestamp":"2026-12-11T10:15:00.000+05:30","instrument_token":"NSE_EQ|INE066F01020","symbol":"HAL","last_price":4805.2,
            "volume":1234567,"oi":0,"net_change":14.7,"prev_close_price":4790.5,"previous_oi":0,"last_trade_time":1797141300000}}}"""
        val q = UpstoxParser.quotes(body).single()
        assertEquals("NSE_EQ|INE066F01020", q.instrumentKey)
        assertEquals(Paise.of("4805.20"), q.lastPrice)
        assertEquals(Paise.of("4790.50"), q.previousClose)
        assertEquals(1234567L, q.volume)
        assertEquals(Instant.ofEpochMilli(1797141300000), q.timestamp)
    }

    /** Audit M8: Upstox sends "data": null when there is nothing; that is empty, not a crash. */
    @Test fun nullDataIsEmpty() {
        val empty = """{"status":"success","data":null}"""
        assertEquals(0, UpstoxParser.quotes(empty).size)
        assertEquals(0, UpstoxParser.candles(empty).size)
        assertEquals(0, UpstoxParser.search(empty).size)
        assertEquals(0, UpstoxParser.news(empty).size)
    }

    /** Review 2026-12-31: a null list inside "data" is empty too. The backtest lab closed the app on one. */
    @Test fun nullListsInsideDataAreEmpty() {
        fun ok(data: String) = """{"status":"success","data":$data}"""
        assertEquals(0, UpstoxParser.candles(ok("""{"candles":null}""")).size)
        assertEquals(0, UpstoxParser.incomeStatement(ok("""{"income_statement":null}""")).size)
        assertEquals(0, UpstoxParser.incomeStatement(ok("""{"income_statement":[{"category":"revenue","history":null}]}""")).size)
        assertEquals(0, UpstoxParser.fullStatement(ok("""{"full_statement":null}""")).size)
        assertEquals(0, UpstoxParser.fullStatement(ok("""{"full_statement":[{"particular":"EPS - Basic","history":null}]}""")).size)
        assertEquals(0, UpstoxParser.shareHoldings(ok("null")).size)
        assertEquals(0, UpstoxParser.news(ok("""{"NSE_EQ|X":null}""")).size)
    }

    /** Review 2027-01-01: an entry that is not an object or list is skipped; before, it could close the app on a refresh. */
    @Test fun entriesOfTheWrongKindAreSkipped() {
        fun ok(data: String) = """{"status":"success","data":$data}"""
        assertEquals(listOf("K"), UpstoxParser.search(ok("""[null,"x",{"instrument_key":"K"}]""")).map { it.instrumentKey })
        assertEquals(0, UpstoxParser.quotes(ok("""{"A":null,"B":"x"}""")).size)
        assertEquals(1, UpstoxParser.candles(ok("""{"candles":[null,"x",[{},1,1,1,1,1],["2026-12-10T00:00:00+05:30",1,{},1,1,1],
            ["2026-12-10T00:00:00+05:30",1,1,1,1,1,null]]}""")).size)
        assertNull(UpstoxParser.optionChain(ok("[null]"), "HAL", 150, Instant.EPOCH))
        assertEquals(0, UpstoxParser.keyRatios(ok("[null]")).size)
        assertEquals(0, UpstoxParser.incomeStatement(ok("""{"income_statement":[null,{"category":"revenue","history":[null]}]}""")).size)
        assertEquals(0, UpstoxParser.fullStatement(ok("""{"full_statement":[null,{"particular":"EPS","history":["x"]}]}""")).size)
        assertEquals(0, UpstoxParser.shareHoldings(ok("[null]")).size)
        assertEquals(0, UpstoxParser.news(ok("""{"NSE_EQ|X":[null]}""")).size)
        assertFailsWith<UpstoxException> { UpstoxParser.quotes("""{"status":"error","errors":["x"]}""") }
    }

    @Test fun anOptionChainWithoutAnExpirySaysSo() {
        val body = """{"status":"success","data":[{"strike_price":4400,"underlying_spot_price":4805.2}]}"""
        assertFailsWith<UpstoxException> { UpstoxParser.optionChain(body, "HAL", 150, java.time.Instant.EPOCH) }
    }

    @Test fun errorStatusThrows() {
        val e = assertFailsWith<UpstoxException> { UpstoxParser.quotes("""{"status":"error","errors":[{"errorCode":"UDAPI100050","message":"Invalid token used to access API"}]}""") }
        assertEquals("Invalid token used to access API", e.message)
    }

    @Test fun candlesOldestFirst() {
        val body = """{"status":"success","data":{"candles":[["2026-12-10T00:00:00+05:30",4790,4850,4770,4805.2,2000,0],["2026-12-09T00:00:00+05:30",4700,4800,4690,4790,1500,0]]}}"""
        val c = UpstoxParser.candles(body)
        assertEquals(2, c.size)
        assertTrue(c[0].time < c[1].time)
        assertEquals(4805.2, c[1].close)
    }

    @Test fun optionChain() {
        val body = """{"status":"success","data":[
          {"expiry":"2026-12-29","pcr":1.2,"strike_price":4400,"underlying_key":"NSE_EQ|X","underlying_spot_price":4805.2,
           "call_options":{"instrument_key":"NSE_FO|1","market_data":{"ltp":0,"volume":0,"oi":0,"close_price":0,"prev_oi":0},"option_greeks":{"iv":0}},
           "put_options":{"instrument_key":"NSE_FO|2","market_data":{"ltp":10.0,"volume":500,"oi":90000,"close_price":12,"prev_oi":75000},"option_greeks":{"iv":36.5}}},
          {"expiry":"2026-12-29","pcr":0.8,"strike_price":5000,"underlying_key":"NSE_EQ|X","underlying_spot_price":4805.2,
           "call_options":{"instrument_key":"NSE_FO|3","market_data":{"ltp":42.5,"volume":900,"oi":120000,"close_price":40,"prev_oi":110000},"option_greeks":{"iv":31.2}},
           "put_options":{"instrument_key":"NSE_FO|4","market_data":{"ltp":230,"volume":20,"oi":15000,"close_price":250,"prev_oi":15000},"option_greeks":{"iv":33}}}]}"""
        val ch = UpstoxParser.optionChain(body, "HAL", 150, Instant.EPOCH)!!
        assertEquals(LocalDate.of(2026, 12, 29), ch.expiry)
        assertEquals(Paise.of("4805.20"), ch.underlyingPrice)
        val r4400 = ch.rows.first()
        assertNull(r4400.callLtp, "untraded call must be unavailable, not zero")
        assertEquals(Paise.of("10"), r4400.putLtp)
        assertEquals(15000L, r4400.putOiChange)
        assertEquals(0.365, r4400.putIv!!, 1e-12)
        assertEquals(Paise.of("42.50"), ch.rows[1].callLtp)
        assertEquals(Paise.of("12"), r4400.putPrevClose, "previous close parsed for today's P&L")
        assertNull(r4400.callPrevClose, "zero close is unavailable")
    }

    @Test fun searchFutures() {
        val body = """{"status":"success","data":[{"name":"HAL","segment":"NSE_FO","exchange":"NSE","instrument_key":"NSE_FO|12345","trading_symbol":"HAL FUT 29 DEC 26",
            "lot_size":150,"instrument_type":"FUT","expiry":"2026-12-29","underlying_key":"NSE_EQ|INE066F01020","underlying_symbol":"HAL","strike_price":0.0,"minimum_lot":150}],"meta_data":{}}"""
        val r = UpstoxParser.search(body).single()
        assertEquals("FUT", r.instrumentType)
        assertEquals(150, r.lotSize)
        assertEquals(LocalDate.of(2026, 12, 29), r.expiry)
    }

    @Test fun fundamentalsAndNews() {
        val ratios = UpstoxParser.keyRatios("""{"status":"success","data":[{"name":"P/E","company_value":"35.20","sector_value":"40"},{"name":"ROE","company_value":"26.1","sector_value":"15"},{"name":"ROA","company_value":"-","sector_value":"1"}]}""")
        assertEquals(listOf("P/E", "ROE"), ratios.map { it.name })
        val inc = UpstoxParser.incomeStatement("""{"status":"success","data":{"type":"consolidated","time_period":"yearly","units_in":"crore","income_statement":[
            {"category":"revenue","history":[{"value":30981,"period":"Mar 2025","change":"+3%"},{"value":33500,"period":"Mar 2026"}]},
            {"category":"net_profit","history":[{"value":8364,"period":"Mar 2025"}]}]}}""")
        assertEquals(3, inc.size)
        val news = UpstoxParser.news("""{"status":"success","data":{"NSE_EQ|X":[
            {"heading":"HAL wins order","summary":"s","article_link":"https://e.com/a","published_time":2000},
            {"heading":"HAL wins order!","summary":"dup","article_link":"https://e.com/b","published_time":1000},
            {"heading":"Results","summary":null,"article_link":null,"published_time":3000}]}}""")
        assertEquals(listOf("Results", "HAL wins order"), news.map { it.heading })
    }
}
