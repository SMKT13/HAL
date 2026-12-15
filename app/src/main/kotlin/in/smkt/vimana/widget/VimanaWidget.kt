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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Redraws in the background, for callers that cannot wait. Failures are ignored: the widget is display only. */
        fun requestUpdate(context: Context) {
            scope.launch { runCatching { updateAll(context) } }
        }

        /** Redraws every placed widget; does nothing when none is placed. */
        suspend fun updateAll(context: Context, c: AppContainer = container(context)) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, VimanaWidget::class.java))
            if (ids.isNotEmpty()) push(context, manager, ids, c)
        }

        private fun container(context: Context) = (context.applicationContext as VimanaApp).container

        private suspend fun push(context: Context, manager: AppWidgetManager, ids: IntArray, c: AppContainer = container(context)) {
            val views = render(context, text(c))
            ids.forEach { manager.updateAppWidget(it, views) }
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
