package `in`.smkt.vimana

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.widget.VimanaWidget
import `in`.smkt.vimana.widget.WidgetSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows.shadowOf
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class WidgetTest {
    private lateinit var app: Application
    private lateinit var db: VimanaDatabase
    private lateinit var c: AppContainer
    private val ist = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 15, 14, 30, 0, 0, ist)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).allowMainThreadQueries().build()
        c = AppContainer(app) { db }
        VimanaWidget.containerOf = { c }
        runBlocking {
            db.market().upsertQuotes(listOf(QuoteEntity(MarketKeys.SPOT, 498_035, 490_000, null, null, null, "test",
                now.minusMinutes(5).toInstant().toEpochMilli())))
        }
    }
    @After fun tearDown() {
        runBlocking { VimanaWidget.awaitIdle() }
        VimanaWidget.containerOf = { (it.applicationContext as VimanaApp).container }
        db.close()
    }

    private fun inflate(size: WidgetSize = WidgetSize.DEFAULT): View {
        val views = VimanaWidget.render(app, runBlocking { VimanaWidget.text(c, now) }, size)
        return views.apply(app, FrameLayout(app))
    }

    @Test fun showsStoredPriceAndKeepsPrivateFiguresOffByDefault() {
        val v = inflate()
        assertEquals("4,980.35", v.findViewById<TextView>(R.id.widget_price).text.toString())
        assertEquals("+80.35 (+1.64%)", v.findViewById<TextView>(R.id.widget_change).text.toString())
        assertEquals("14:25", v.findViewById<TextView>(R.id.widget_time).text.toString())
        assertEquals(View.GONE, v.findViewById<TextView>(R.id.widget_mine).visibility)
        assertFalse(v.contentDescription.toString().contains("Loss"))
    }

    @Test fun ownFiguresAppearOnlyAfterTurningThemOn() {
        runBlocking { c.settings.setWidgetShowsMine(true) }
        val mine = inflate().findViewById<TextView>(R.id.widget_mine)
        assertEquals(View.VISIBLE, mine.visibility)
        assertTrue(mine.text.toString(), mine.text.startsWith("Today ") && "Loss left" in mine.text)
        runBlocking { c.settings.setWidgetShowsMine(false) }
    }

    private fun storeBars() = runBlocking {
        val open = now.toLocalDate().atTime(9, 15).atZone(ist)
        // 09:15 to 14:25, plus yesterday's last bar, which must not count towards today's range
        db.market().upsertCandles((listOf(open.minusDays(1).plusHours(6)) + (0 until 62).map { open.plusMinutes(it * 5L) }).mapIndexed { i, t ->
            val p = if (i == 0) 4000.0 else 4900.0 + i
            CandleEntity(MarketKeys.SPOT, "5m", t.toInstant().toEpochMilli(), p, p + 1, p - 1, p, 10, null, "test", t.toInstant().toEpochMilli())
        })
    }

    @Test fun wideWidgetShowsTheDaysLineAndRange() {
        assertEquals("no bars, no line", View.GONE, inflate().findViewById<View>(R.id.widget_chart).visibility)
        storeBars()
        val v = inflate()
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.widget_chart).visibility)
        assertEquals("Day 4,900 to 4,980", v.findViewById<TextView>(R.id.widget_day).text.toString())
    }

    /** Review 2026-12-26: a price from before the open was drawn as the end of the last session's line. */
    @Test fun aPreOpenPriceDoesNotEndYesterdaysLine() {
        storeBars()
        val spot = runBlocking { db.market().observeQuotes().first() }.first { it.instrumentKey == MarketKeys.SPOT }
        fun chartAt(h: Int, m: Int) = runBlocking {
            val asOf = now.toLocalDate().plusDays(1).atTime(h, m).atZone(ist)
            // The last session ran to its close.
            db.market().upsertCandles((0 until 12).map { i ->
                val t = now.toLocalDate().atTime(14, 30).plusMinutes(i * 5L).atZone(ist).toInstant().toEpochMilli()
                CandleEntity(MarketKeys.SPOT, "5m", t, 4970.0, 4971.0, 4969.0, 4970.0, 10, null, "test", t)
            })
            db.market().upsertQuotes(listOf(spot.copy(asOfMillis = asOf.toInstant().toEpochMilli())))
            VimanaWidget.text(c, asOf).chart
        }
        assertNotNull("before 09:00 the price is still the last close", chartAt(8, 30))
        assertNull(chartAt(9, 5))
    }

    @Test fun narrowWidgetSwapsTheLineForYourFigures() {
        storeBars()
        val small = WidgetSize(160, 170)
        assertEquals(View.VISIBLE, inflate(small).findViewById<View>(R.id.widget_chart).visibility)
        runBlocking { c.settings.setWidgetShowsMine(true) }
        val mine = inflate(small)
        assertEquals(View.GONE, mine.findViewById<View>(R.id.widget_chart).visibility)
        assertEquals(View.VISIBLE, mine.findViewById<View>(R.id.widget_mine).visibility)
        runBlocking { c.settings.setWidgetShowsMine(false) }
    }

    @Test fun sizeComesFromTheLauncherAndAShortWidgetHasNoLine() {
        val o = Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 90) }
        assertEquals(WidgetSize(160, 90), WidgetSize.of(o))
        assertEquals(WidgetSize.DEFAULT, WidgetSize.of(Bundle()))
        storeBars()
        assertEquals(View.GONE, inflate(WidgetSize.of(o)).findViewById<View>(R.id.widget_chart).visibility)
        assertEquals("no half-cut range", View.GONE, inflate(WidgetSize(250, 100)).findViewById<View>(R.id.widget_day).visibility)
    }

    @Test fun updateAllDrawsEveryPlacedWidget() {
        val manager = AppWidgetManager.getInstance(app)
        val id = shadowOf(manager).createWidget(VimanaWidget::class.java, R.layout.widget_vimana)
        // Placing the widget starts the launcher's own redraw in the background; the 1.6.1 CI failure was the two
        // redraws touching the widget manager at once (review finding 4). Let it finish first.
        runBlocking { VimanaWidget.awaitIdle(); VimanaWidget.updateAll(app, c) }
        val ids = manager.getAppWidgetIds(ComponentName(app, VimanaWidget::class.java))
        assertTrue(id in ids)
        val view = shadowOf(manager).getViewFor(id)
        assertEquals("4,980.35", view.findViewById<TextView>(R.id.widget_price).text.toString())
    }

    @Test fun aDatabaseThatCannotOpenShowsOpenTheAppInsteadOfCrashing() {
        val broken = AppContainer(app) { error("database locked") }
        VimanaWidget.containerOf = { broken }
        val manager = AppWidgetManager.getInstance(app)
        val id = shadowOf(manager).createWidget(VimanaWidget::class.java, R.layout.widget_vimana)
        runBlocking { VimanaWidget.awaitIdle(); VimanaWidget.updateAll(app, broken) } // must not throw
        val view = shadowOf(manager).getViewFor(id)
        assertEquals("—", view.findViewById<TextView>(R.id.widget_price).text.toString())
        assertEquals("Open Vimana to update", view.findViewById<TextView>(R.id.widget_change).text.toString())
    }
}
