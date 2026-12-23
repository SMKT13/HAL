package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import `in`.smkt.vimana.core.news.NewsType
import `in`.smkt.vimana.core.signals.EventDays
import `in`.smkt.vimana.data.AlertRepository
import `in`.smkt.vimana.data.TradePlanRepository
import `in`.smkt.vimana.data.ask.GeminiClient
import `in`.smkt.vimana.data.ask.GeminiException
import `in`.smkt.vimana.data.ask.NewsSorter
import `in`.smkt.vimana.data.ask.materialFirst
import `in`.smkt.vimana.data.db.AnnouncementEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** Gemini news sorting: what is sent, what is kept, and that a failure hides nothing. */
@RunWith(RobolectricTestRunner::class)
class NewsSorterTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: VimanaDatabase
    private lateinit var server: HttpServer
    private val bodies = CopyOnWriteArrayList<String>()
    @Volatile private var status = 200
    private val on = MutableStateFlow(true)
    private val now = System.currentTimeMillis()

    @Before fun setUp() {
        ctx.getSharedPreferences("news_labels", Context.MODE_PRIVATE).edit().clear().commit()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/decisions") { ex ->
            bodies += ex.requestBody.readBytes().decodeToString()
            // Newest first: the order win, then the price recap.
            val b = (if (status == 200) """{"answers":{"t0":{"type":"choice","choice":"order"},"m0":{"type":"noul","noul":0.96},
                "t1":{"type":"choice","choice":"price"},"m1":{"type":"noul","noul":0.04}}}"""
                else """{"error":{"code":$status,"message":"boom"}}""").toByteArray()
            ex.sendResponseHeaders(status, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close(); server.stop(0) }

    private fun sorter() = NewsSorter(ctx, db, GeminiClient(key = { "AIza-test-key-0123456789" }, baseUrl = "http://127.0.0.1:${server.address.port}"), on)
    private fun alerts(s: NewsSorter) = AlertRepository(ctx, db, TradePlanRepository(db), newsLabels = { s.labels.first() }) { false }
    private suspend fun news(fetchedAt: Long = now) = db.announcements().insertNew(listOf(
        AnnouncementEntity("a", "HAL wins big deal", "secret summary", "Upstox News", 4, null, now - 1_000, false, fetchedAt),
        AnnouncementEntity("b", "HAL shares slip 1% in order-heavy trade", null, "Upstox News", 4, null, now - 2_000, false, fetchedAt),
    ))

    @Test fun labelsOnceAndSendsHeadlinesOnly() = runTest {
        news()
        val s = sorter()
        assertEquals(2, s.update(now))
        assertEquals(0, s.update(now))
        assertEquals("already labelled headlines are not sent again", 1, bodies.size)
        assertTrue(bodies[0].contains("HAL wins big deal")); assertFalse(bodies[0].contains("secret summary"))
        assertEquals(NewsType.ORDER, s.labels.first()!!.getValue("a").type)
        assertEquals("kept for the next start", s.labels.first(), sorter().labels.first())
    }

    @Test fun offSendsNothing() = runTest {
        news(); on.value = false
        val s = sorter()
        assertEquals(0, s.update(now))
        assertTrue(bodies.isEmpty()); assertNull(s.labels.first())
        assertEquals("alerts as before", 2, alerts(s).check(now).size)
    }

    @Test fun routineHeadlinesStayOutOfAlerts() = runTest {
        news()
        val s = sorter(); val a = alerts(s)
        assertTrue("just fetched: wait for the label", a.check(now).isEmpty())
        s.update(now)
        assertEquals(listOf("HAL wins big deal"), a.check(now).map { it.title })
    }

    @Test fun aFailureHidesNothing() = runTest {
        news(fetchedAt = now - 5 * 60_000)
        for (code in listOf(404, 429, 503)) {
            status = code
            val s = sorter()
            try { s.update(now); fail("should report $code") } catch (e: GeminiException) { assertFalse(e.message.orEmpty().isBlank()) }
        }
        assertEquals("both headlines alert", 2, alerts(sorter()).check(now).size)
    }

    @Test fun importantNewsComesFirstAndLabelsDecideEventDays() = runTest {
        news()
        val s = sorter(); s.update(now)
        val l = s.labels.first()!!
        val rows = db.announcements().observeTop(10).first()
        assertEquals(listOf("a"), materialFirst(rows.reversed(), l, 1).map { it.id })
        assertEquals("order unchanged when off", rows.map { it.id }, materialFirst(rows, null, 5).map { it.id })
        assertTrue(EventDays.isEvent("HAL wins big deal", l["a"]))
        assertTrue("the word order alone matches", EventDays.isEvent(rows[1].title, null))
        assertFalse(EventDays.isEvent(rows[1].title, l["b"]))
    }

    @Test fun turningGeminiOffTurnsSortingOff() = runTest {
        val r = SettingsRepository(ctx)
        r.setExternalAiEnabled(true); r.setNewsSorting(true)
        assertTrue(r.settings.first().newsSorting)
        r.setExternalAiEnabled(false)
        assertFalse(r.settings.first().newsSorting)
    }
}
