package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import `in`.smkt.vimana.core.ask.AskMode
import `in`.smkt.vimana.core.ask.Section
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.data.ask.AskOutcome
import `in`.smkt.vimana.data.ask.AskRepository
import `in`.smkt.vimana.data.ask.GeminiClient
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.AppSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class AskRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var server: HttpServer
    private val bodies = CopyOnWriteArrayList<String>()
    private val keys = CopyOnWriteArrayList<String?>()
    @Volatile private var status = 200
    @Volatile private var reply: String? = null
    private val queued = java.util.concurrent.ConcurrentLinkedQueue<Int>()

    private val sections = mapOf(
        Topic.PRICE to Section(Topic.PRICE, listOf("HAL spot ₹4,805.20")),
        Topic.PORTFOLIO to Section(Topic.PORTFOLIO, listOf("Total open P&L -₹42,480.00")),
        Topic.HEDGE to Section(Topic.HEDGE, listOf("Break-even at expiry: ₹4,956.80")),
    )
    private val gemOn = AppSettings(externalAiEnabled = true, geminiConnected = true)

    @Before fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models/good-model") { ex ->
            val b = """{"name":"models/good-model"}""".toByteArray(); ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.createContext("/v1beta/models/missing-model") { ex ->
            val b = """{"error":{"code":404,"message":"not found"}}""".toByteArray(); ex.sendResponseHeaders(404, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.createContext("/v1beta/models") { ex ->
            if (ex.requestMethod == "GET") {
                val b = """{"models":[{"name":"models/gemini-x-pro","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/gemini-x-flash","supportedGenerationMethods":["generateContent","countTokens"]},
                    {"name":"models/text-embedding","supportedGenerationMethods":["embedContent"]}]}""".toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }; return@createContext
            }
            val status = queued.poll() ?: status
            bodies += ex.requestBody.readBytes().decodeToString(); keys += ex.requestHeaders.getFirst("x-goog-api-key")
            val b = (if (status == 200 && reply != null) reply!! else if (status == 200) """{"candidates":[{"content":{"parts":[{"text":"Gemini says hi"}],"role":"model"},"finishReason":"STOP",
                "groundingMetadata":{"groundingChunks":[{"web":{"uri":"https://example.com/a","title":"Example"}}]}}]}"""
                else """{"error":{"code":$status,"message":"boom"}}""").toByteArray()
            ex.sendResponseHeaders(status, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close(); server.stop(0) }

    private fun repo(key: String? = "AIza-test-key-0123456789") =
        AskRepository(db, GeminiClient(key = { key }, baseUrl = "http://127.0.0.1:${server.address.port}")) { key != null }
    private suspend fun msgs() = db.chat().observeConversation(1).first()

    @Test fun localWhenGeminiOff() = runTest {
        repo().ask(1, "What is my open P&L?", AskMode.STANDARD, AppSettings(), sections, ShareChoice.ASK)
        assertTrue(bodies.isEmpty())
        val m = msgs()
        assertEquals(2, m.size)
        assertEquals("LOCAL", m[1].provider)
        assertTrue(m[1].text.contains("-₹42,480.00"))
    }

    /** Review 2027-01-01: a reply that was not the expected JSON closed the app instead of falling back. */
    @Test fun anUnreadableReplyFallsBackToTheDevice() = runTest {
        for (bad in listOf("<html>busy</html>", "[]", """{"candidates":["x"]}""", """{"promptFeedback":{"blockReason":{}}}""",
            """{"candidates":[{"content":{"parts":{}}}]}""", """{"candidates":[{"content":{"parts":[{"text":{}}]}}]}""")) {
            reply = bad
            repo().ask(1, "What is the price?", AskMode.STANDARD, gemOn, sections, ShareChoice.ASK)
            val a = msgs().last()
            assertEquals(bad, "LOCAL", a.provider)
            assertTrue(a.text, "Gemini was unavailable" in a.text)
        }
    }

    @Test fun asksConsentBeforeSendingPortfolio() = runTest {
        val o = repo().ask(1, "What is my open P&L?", AskMode.STANDARD, gemOn, sections, ShareChoice.ASK)
        assertTrue(o is AskOutcome.NeedsConsent)
        assertTrue("nothing sent", bodies.isEmpty())
        assertTrue("nothing stored", msgs().isEmpty())
    }

    @Test fun withoutPortfolioSendsOnlyMarketData() = runTest {
        repo().ask(1, "What is my open P&L at this price?", AskMode.STANDARD, gemOn, sections, ShareChoice.WITHOUT_PORTFOLIO)
        assertEquals(1, bodies.size)
        assertEquals("AIza-test-key-0123456789", keys[0])
        assertTrue(bodies[0].contains("4,805.20"))
        assertFalse(bodies[0].contains("42,480"))
        assertFalse(bodies[0].contains("4,956.80"))
        val a = msgs().last()
        assertEquals("GEMINI", a.provider); assertFalse(a.sharedPortfolio)
        assertTrue(a.text.contains("was not shared"))
    }

    @Test fun shareOnceSendsPortfolioAndRecordsIt() = runTest {
        repo().ask(1, "What is my open P&L?", AskMode.STANDARD, gemOn, sections, ShareChoice.SHARE_ONCE)
        assertTrue(bodies[0].contains("42,480"))
        assertTrue(msgs().last().sharedPortfolio)
    }

    @Test fun deepResearchUsesWebSearchAndListsSources() = runTest {
        repo().ask(1, "Full review", AskMode.DEEP_RESEARCH, gemOn.copy(aiPortfolioConsent = true), sections, ShareChoice.ASK)
        assertTrue(bodies[0].contains("google_search"))
        assertTrue(msgs().last().text.contains("[Example](https://example.com/a)"))
    }

    @Test fun retriesWhenModelOverloaded() = runTest {
        queued += listOf(503, 503)
        repo().ask(1, "What is HAL trading at?", AskMode.STANDARD, gemOn, sections, ShareChoice.ASK)
        assertEquals(3, bodies.size)
        assertEquals("GEMINI", msgs().last().provider)
    }

    @Test fun validateChecksKeyAndModelWithoutGenerating() = runTest {
        val g = GeminiClient(key = { "AIza-test-key-0123456789" }, baseUrl = "http://127.0.0.1:${server.address.port}")
        assertEquals(null, g.validate("good-model"))
        val err = g.validate("missing-model")!!
        assertTrue(err, err.contains("gemini-x-flash, gemini-x-pro"))
        assertFalse(err.contains("embedding"))
        assertTrue("no generation calls", bodies.isEmpty())
    }

    @Test fun oddModelNamesAreRefusedBeforeAnyCall() = runTest {
        assertTrue(GeminiClient.isModelName("gemini-3.8-flash"))
        assertFalse(GeminiClient.isModelName("x/../y"))
        assertFalse(GeminiClient.isModelName("a?b"))
        assertFalse(GeminiClient.isModelName(""))
        val g = GeminiClient(key = { "AIza-test-key-0123456789" }, baseUrl = "http://127.0.0.1:${server.address.port}")
        assertEquals(GeminiClient.MODEL_NAME_RULE, g.validate("../models"))
        assertTrue("no calls made", bodies.isEmpty())
    }

    @Test fun geminiFailureFallsBackToLocal() = runTest {
        status = 400
        repo().ask(1, "What is HAL trading at?", AskMode.STANDARD, gemOn, sections, ShareChoice.ASK)
        val a = msgs().last()
        assertEquals("LOCAL", a.provider)
        assertTrue(a.text.startsWith("Gemini was unavailable"))
        assertTrue(a.text.contains("4,805.20"))
    }
}
