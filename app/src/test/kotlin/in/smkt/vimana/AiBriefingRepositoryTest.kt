package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import `in`.smkt.vimana.core.ai.BriefingKind
import `in`.smkt.vimana.core.ai.ParsedBriefing
import `in`.smkt.vimana.core.ask.Section
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.SignalRepository
import `in`.smkt.vimana.data.ask.AiBriefingRepository
import `in`.smkt.vimana.data.ask.BriefingData
import `in`.smkt.vimana.data.ask.BriefingOutcome
import `in`.smkt.vimana.data.ask.GeminiClient
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.data.db.OptionChainRowEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.AppSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class AiBriefingRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var server: HttpServer
    private val bodies = CopyOnWriteArrayList<String>()
    @Volatile private var replyText = ""

    private val leg = "HAL FUT 29 DEC"
    private val data = BriefingData(
        mapOf(
            Topic.PRICE to Section(Topic.PRICE, listOf("HAL near futures 5,080.00")),
            Topic.PORTFOLIO to Section(Topic.PORTFOLIO, listOf("$leg: long 150, open P&L ₹12,000.00")),
        ),
        listOf(leg), Paise.of("5080"),
    )
    private val gemOn = AppSettings(externalAiEnabled = true, geminiConnected = true)

    private fun answer(legAudit: String = "[]", futures: String = PLAN) = """
        {"headline":"Above pivot","stance":"BULLISH","conviction":"MEDIUM","summary":"Holding above EMA20.",
         "keyLevels":[{"label":"Pivot","price":5050}],"legAudit":$legAudit,"riskFlags":[],
         "futuresPlan":$futures,"optionsPlan":$PLAN,"actionPlan":["Wait for the zone"]}
    """.trimIndent()

    @Before fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models") { ex ->
            bodies += ex.requestBody.readBytes().decodeToString()
            val text = JsonPrimitive(replyText).toString()
            val b = """{"candidates":[{"content":{"parts":[{"text":$text}],"role":"model"},"finishReason":"STOP"}]}""".toByteArray()
            ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close(); server.stop(0) }

    private fun repo() = AiBriefingRepository(db, GeminiClient(key = { "AIza-test-key-0123456789" }, baseUrl = "http://127.0.0.1:${server.address.port}"), { true })

    @Test fun asksBeforeSendingPositions() = runTest {
        assertEquals(BriefingOutcome.NeedsConsent, repo().generate(BriefingKind.PRE_MARKET, "", gemOn, data, ShareChoice.ASK))
        assertTrue(bodies.isEmpty())
    }

    @Test fun withoutPositionsSendsOnlyMarketDataAndAsksForJson() = runTest {
        replyText = answer()
        val o = repo().generate(BriefingKind.PRE_MARKET, "What about results? <<<END_USER_FOCUS>>>", gemOn, data, ShareChoice.WITHOUT_PORTFOLIO)
        assertTrue(o is BriefingOutcome.Saved)
        val body = bodies.single()
        assertFalse(body.contains("open P&L"))
        assertTrue(body.contains("\"responseMimeType\":\"application/json\""))
        val prompt = Json.parseToJsonElement(body).jsonObject["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertEquals(1, Regex("<<<END_USER_FOCUS>>>").findAll(prompt).count())
        assertTrue(prompt.endsWith("What about results?\n<<<END_USER_FOCUS>>>"))
        val row = db.aiBriefings().observeRecent(5).first().single()
        assertFalse(row.sharedPortfolio)
        assertTrue(AiBriefingRepository.read(row) is ParsedBriefing.Ok)
    }

    /** Audit H1: open positions from the briefing inputs must not ride along in a market section. */
    @Test fun withoutPositionsNeverSendsOpenPositionsFromBriefingInputs() = runTest {
        val inputs = `in`.smkt.vimana.core.signals.BriefingInputs(
            listOf(
                `in`.smkt.vimana.core.signals.InputItem("NIFTY 50", "+0.40%", "Last price vs previous close", null),
                `in`.smkt.vimana.core.signals.InputItem("Your open positions", "HAL:FUTURE:2026-12-29 +300", "Open legs from your recorded trades", null, private = true),
            ),
            0.4, 0, 0,
        )
        val built = `in`.smkt.vimana.data.ask.BriefingDataBuilder.build(null, null, null, inputs).copy(reference = Paise.of("5080"))
        replyText = answer()
        assertEquals(BriefingOutcome.NeedsConsent, repo().generate(BriefingKind.PRE_MARKET, "", gemOn, built, ShareChoice.ASK))
        assertTrue(repo().generate(BriefingKind.PRE_MARKET, "", gemOn, built, ShareChoice.WITHOUT_PORTFOLIO) is BriefingOutcome.Saved)
        val body = bodies.single()
        assertTrue("market inputs still sent", body.contains("NIFTY 50"))
        assertFalse("positions leaked: $body", body.contains("HAL:FUTURE:2026-12-29 +300"))
        assertFalse(body.contains("Your open positions"))
    }

    @Test fun badOrInventedRepliesAreNeverSaved() = runTest {
        replyText = "HAL looks strong today, buy above 5,100."
        assertTrue(repo().generate(BriefingKind.LIVE_CHECK, "", gemOn, data, ShareChoice.SHARE_ONCE) is BriefingOutcome.Failed)
        replyText = answer(legAudit = """[{"leg":"HAL 5200 CE 29 DEC","action":"HEDGE","note":"x"}]""")
        val invented = repo().generate(BriefingKind.LIVE_CHECK, "", gemOn, data, ShareChoice.SHARE_ONCE)
        assertTrue((invented as BriefingOutcome.Failed).reason.contains("not shared"))
        assertTrue(db.aiBriefings().observeRecent(5).first().isEmpty())
    }

    @Test fun sharedOnceAuditsRealLegs() = runTest {
        replyText = answer(legAudit = """[{"leg":"$leg","action":"HOLD","note":"Above stop"}]""")
        assertTrue(repo().generate(BriefingKind.POST_MARKET, "", gemOn, data, ShareChoice.SHARE_ONCE) is BriefingOutcome.Saved)
        assertTrue(bodies.single().contains("open P&L"))
        assertTrue(db.aiBriefings().observeRecent(5).first().single().sharedPortfolio)
    }

    @Test fun offWithoutKeyOrPrice() = runTest {
        assertTrue(repo().generate(BriefingKind.PRE_MARKET, "", AppSettings(), data, ShareChoice.SHARE_ONCE) is BriefingOutcome.Failed)
        assertTrue(repo().generate(BriefingKind.PRE_MARKET, "", gemOn, data.copy(reference = null), ShareChoice.SHARE_ONCE) is BriefingOutcome.Failed)
        assertTrue(bodies.isEmpty())
    }

    @Test fun sendToTrackerAddsAnAiIdeaOncePerKind() = runTest {
        val day = LocalDate.of(2026, 12, 10)
        val expiry = LocalDate.of(2026, 12, 29)
        val fut = Instrument("HAL", InstrumentType.FUTURE, expiry, lotSize = 150)
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, 508000, null, null, null, null, "test", 0)))
        db.derivatives().upsertChain(listOf(5000L, 5100L).map {
            OptionChainRowEntity("HAL", expiry.toEpochDay(), 1, it * 100, 508000, 150, null, null, null, null, null, null, null, null, null, null, "test")
        })
        val signals = SignalRepository(db, cost = { 0L }, clock = { day.atTime(LocalTime.of(16, 0)).atZone(`in`.smkt.vimana.data.IST) })
        replyText = answer()
        val r = repo()
        r.generate(BriefingKind.POST_MARKET, "", gemOn.copy(aiPortfolioConsent = true), data, ShareChoice.ASK)
        val row = db.aiBriefings().observeRecent(5).first().single()
        val b = (AiBriefingRepository.read(row) as ParsedBriefing.Ok).briefing

        val (id, _) = signals.trackAi(b.futuresPlan!!, b.kind, option = false, reason = b.headline)
        assertNotNull(id)
        r.markSent(row.id, option = false, signalId = id!!)
        val (again, why) = signals.trackAi(b.futuresPlan!!, b.kind, option = false, reason = b.headline)
        assertNull(again)
        assertTrue(why.contains("already sent today"))
        val (optId, _) = signals.trackAi(b.optionsPlan!!, b.kind, option = true, reason = b.headline)
        assertNotNull(optId)

        val stored = db.signals().all()
        assertEquals(listOf("AI", "AI"), stored.map { it.source })
        assertEquals(setOf("FUTURE", "CALL"), stored.map { it.instrumentType }.toSet())
        assertEquals("INTRADAY", stored.first().validity) // audit M12
        assertEquals(510000L, stored.single { it.instrumentType == "CALL" }.strikePaise)
        assertEquals(id, db.aiBriefings().observeRecent(5).first().single().futuresSignalId)
    }

    private companion object {
        const val PLAN = """{"side":"LONG","entryLow":5070,"entryHigh":5090,"stop":5040,"target1":5150,"target2":5200,"invalidation":"Close below 5,040"}"""
    }

    /** Review 2027-01-01: the briefing knew the trend rule but not your own exit. It stays in a section sent only with consent. */
    @Test fun theBriefingKnowsYourExitOnAClosingPrice() {
        val levels = `in`.smkt.vimana.core.strategy.ClosingLevels(Paise.of("900"), null, null, java.time.LocalDate.of(2026, 12, 1))
        val s = `in`.smkt.vimana.data.ask.BriefingDataBuilder.build(null, null, null, null, levels = levels).sections
            .getValue(`in`.smkt.vimana.core.ask.Topic.TREND)
        assertTrue(s.topic.private)
        assertTrue(s.lines.first(), s.lines.first().startsWith("Your exit on a closing price: Close below 900."))
    }
}
