package `in`.smkt.vimana.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import `in`.smkt.vimana.MainActivity
import `in`.smkt.vimana.R
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.VimanaApp
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketClock
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.widget.Move
import `in`.smkt.vimana.core.widget.WidgetChart
import `in`.smkt.vimana.core.widget.WidgetText
import `in`.smkt.vimana.core.widget.WidgetTexts
import `in`.smkt.vimana.data.db.toCore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Home screen widget: HAL price, the day's change, when it was stored and the session's price line. Made narrow, the
 * line moves under the price. Your P&L and loss left are added only when turned on in Settings.
 * Read only; it shows what the app last stored and never fetches on its own.
 * The app updates it after each refresh.
 */
class VimanaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context, manager, ids)

    /** Resized: the line is drawn to fit, so it needs a redraw. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) =
        redraw(context, manager, intArrayOf(id))

    private fun redraw(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending: PendingResult? = goAsync() // null when Android did not start this as a broadcast
        scope.launch {
            try { push(context, manager, ids) } finally { pending?.finish() }
        }
    }

    companion object {
        private val IST: ZoneId = ZoneId.of("Asia/Kolkata")
        private val job = SupervisorJob()
        private val scope = CoroutineScope(job + Dispatchers.Default)
        /** One redraw at a time: a launcher update and an app refresh can arrive together. */
        private val pushLock = kotlinx.coroutines.sync.Mutex()

        /** Waits for background redraws already started (tests use it so nothing runs on after them). */
        @androidx.annotation.VisibleForTesting
        internal suspend fun awaitIdle() { job.children.toList().forEach { it.join() } }

        /** Redraws in the background, for callers that cannot wait. Failures are ignored: the widget is display only. */
        fun requestUpdate(context: Context) {
            scope.launch { updateAll(context) }
        }

        /** Redraws every placed widget; does nothing when none is placed. */
        suspend fun updateAll(context: Context, c: AppContainer = container(context)) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, VimanaWidget::class.java))
            if (ids.isNotEmpty()) push(context, manager, ids, c)
        }

        /** Where the widget gets the app's data; tests swap in their own so launcher updates use the test database. */
        @androidx.annotation.VisibleForTesting
        internal var containerOf: (Context) -> AppContainer = { (it.applicationContext as VimanaApp).container }

        private fun container(context: Context) = containerOf(context)

        private suspend fun push(context: Context, manager: AppWidgetManager, ids: IntArray, c: AppContainer = container(context)) =
            pushLock.withLock {
                val text = safeText(c)
                ids.forEach { manager.updateAppWidget(it, render(context, text, WidgetSize.of(manager.getAppWidgetOptions(it)))) }
            }

        /**
         * The widget runs in the background from the launcher, so a failure here must never end the app (for example
         * a database that cannot be opened). It then shows a plain "open the app" state instead. Cancellation is kept.
         */
        @Suppress("TooGenericExceptionCaught", "SwallowedException") // the widget shows the failure as "open the app"
        suspend fun safeText(c: AppContainer): WidgetText = try {
            text(c)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WidgetTexts.unavailable()
        }

        /** What the widget shows, from stored data only. */
        suspend fun text(c: AppContainer, now: ZonedDateTime = ZonedDateTime.now(IST)): WidgetText {
            val s = c.settings.settings.first()
            val q = c.database.market().observeQuotes().first().firstOrNull { it.instrumentKey == MarketKeys.SPOT }
            val p = if (s.widgetShowsMine) c.portfolio.state.first() else null
            val asOf = q?.let { Instant.ofEpochMilli(it.asOfMillis).atZone(IST) }
            // From 09:00 to the open the price is a pre-open one: it belongs to neither the last session's line nor a new one.
            val chart = if (q == null || asOf == null || MarketClock.session(asOf, s.holidays) == MarketClock.Session.PRE_OPEN) null else {
                val session = MarketCalendar.sessionOf(asOf, s.holidays)
                val bars = c.database.market().candles(MarketKeys.SPOT, "5m")
                WidgetChart.of(bars.map { it.toCore() }, session, Paise(q.lastPaise).rupees, asOf, q.previousClosePaise?.let { Paise(it).rupees })
            }
            return WidgetTexts.build(
                last = q?.let { Paise(it.lastPaise) },
                previousClose = q?.previousClosePaise?.let { Paise(it) },
                asOf = asOf,
                now = now,
                showMine = s.widgetShowsMine,
                todayPnl = p?.summary?.todayPnl?.takeIf { p.summary.valuations.isNotEmpty() },
                lossLeft = p?.lossRecovery?.remainingRealised,
                pnlDay = p?.pnlDay,
                chart = chart,
            )
        }

        fun render(context: Context, t: WidgetText, size: WidgetSize = WidgetSize.DEFAULT): RemoteViews = RemoteViews(
            context.packageName, if (size.narrow) R.layout.widget_vimana_small else R.layout.widget_vimana,
        ).apply {
            val color = context.getColor(
                when (t.move) {
                    Move.UP -> R.color.widget_gain
                    Move.DOWN -> R.color.widget_loss
                    Move.FLAT, Move.UNKNOWN -> R.color.widget_muted
                },
            )
            setTextViewText(R.id.widget_price, t.price)
            setTextViewText(R.id.widget_change, t.change)
            setTextColor(R.id.widget_change, color)
            setTextViewText(R.id.widget_time, t.asOf)
            // Your figures take the place of the day's range, or of the line when the widget is narrow.
            val font = context.resources.configuration.fontScale
            val mine = t.mine?.takeIf { size.fits(lines = 2, font) }
            showText(R.id.widget_mine, mine)
            if (!size.narrow) showText(R.id.widget_day, t.day?.takeIf { mine == null && size.fits(lines = 1, font) })
            val image = t.chart?.takeIf { !size.narrow || mine == null }?.let { WidgetChartImage.draw(context, it, size, color) }
            image?.let { setImageViewBitmap(R.id.widget_chart, it) }
            setViewVisibility(R.id.widget_chart, if (image == null) View.GONE else View.VISIBLE)
            setContentDescription(R.id.widget_root, t.description)
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }

        private fun RemoteViews.showText(id: Int, text: String?) {
            text?.let { setTextViewText(id, it) }
            setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
        }
    }
}
