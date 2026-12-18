package `in`.smkt.vimana

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.widget.VimanaWidget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun inflate(): View {
        val views = VimanaWidget.render(app, runBlocking { VimanaWidget.text(c, now) })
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
