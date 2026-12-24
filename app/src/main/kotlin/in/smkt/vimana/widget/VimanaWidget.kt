package `in`.smkt.vimana.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import `in`.smkt.vimana.MainActivity
import `in`.smkt.vimana.R
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.VimanaApp
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.widget.Move
import `in`.smkt.vimana.core.widget.WidgetText
import `in`.smkt.vimana.core.widget.WidgetTexts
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
 * Home screen widget: HAL price, the day's change and when it was stored. Your P&L and loss left are added
 * only when turned on in Settings. Read only; it shows what the app last stored and never fetches on its own.
 * The app updates it after each refresh.
 */
class VimanaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try { push(context, manager, ids) } finally { pending.finish() }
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
                val views = render(context, safeText(c))
                ids.forEach { manager.updateAppWidget(it, views) }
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
            return WidgetTexts.build(
                last = q?.let { Paise(it.lastPaise) },
                previousClose = q?.previousClosePaise?.let { Paise(it) },
                asOf = q?.let { Instant.ofEpochMilli(it.asOfMillis).atZone(IST) },
                now = now,
                showMine = s.widgetShowsMine,
                todayPnl = p?.summary?.todayPnl?.takeIf { p.summary.valuations.isNotEmpty() },
                lossLeft = p?.lossRecovery?.remainingRealised,
                pnlDay = p?.pnlDay,
            )
        }

        fun render(context: Context, t: WidgetText): RemoteViews = RemoteViews(context.packageName, R.layout.widget_vimana).apply {
            setTextViewText(R.id.widget_price, t.price)
            setTextViewText(R.id.widget_change, t.change)
            setTextColor(R.id.widget_change, context.getColor(
                when (t.move) {
                    Move.UP -> R.color.widget_gain
                    Move.DOWN -> R.color.widget_loss
                    Move.FLAT, Move.UNKNOWN -> R.color.widget_muted
                },
            ))
            setTextViewText(R.id.widget_time, t.asOf)
            if (t.mine != null) {
                setTextViewText(R.id.widget_mine, t.mine)
                setViewVisibility(R.id.widget_mine, View.VISIBLE)
            } else {
                setViewVisibility(R.id.widget_mine, View.GONE)
            }
            setContentDescription(R.id.widget_root, t.description)
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
    }
}
