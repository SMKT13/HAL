package `in`.smkt.vimana.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import `in`.smkt.vimana.R
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.ClosingRules
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.core.strategy.Compliance
import `in`.smkt.vimana.core.strategy.ExitAlerts
import `in`.smkt.vimana.core.strategy.ExitReason
import `in`.smkt.vimana.core.strategy.TrendAlerts
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.db.NotificationEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import `in`.smkt.vimana.core.portfolio.LegAlert
import `in`.smkt.vimana.core.portfolio.LegAlerts
import `in`.smkt.vimana.data.db.PriceAlertEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.AnnouncementEntity
import `in`.smkt.vimana.core.news.NewsLabel

/**
 * Creates alerts for trade-plan exit rules (from live prices and from daily candles) and for
 * new news. Each event is stored once; exit alerts can also appear as phone notifications.
 * Alerts only inform: nothing is ever traded.
 */
class AlertRepository(
    private val context: Context,
    private val db: VimanaDatabase,
    private val plans: TradePlanRepository,
    /** Exit and re-entry signal for the open HAL book; null with too few daily prices. */
    private val trend: suspend () -> TrendSignal? = { null },
    /** Headline labels by news id; null while news sorting is off. */
    private val newsLabels: suspend () -> Map<String, NewsLabel>? = { null },
    /** HAL's closes against the owner's exit price; null without one or without a long position. */
    private val closing: suspend () -> ClosingStatus? = { null },
    private val phoneAlertsEnabled: suspend () -> Boolean,
) {
    private val lock = Mutex()

    suspend fun check(nowMillis: Long = System.currentTimeMillis()): List<NotificationEntity> = lock.withLock {
        val created = mutableListOf<NotificationEntity>()
        val phone = phoneAlertsEnabled()
        // Stored and shown as one step: leaving the app stops this check, and a stored alert is never raised again.
        suspend fun add(n: NotificationEntity) = withContext(NonCancellable) {
            if (db.notifications().insert(n) != -1L) {
                created += n
                if (phone && n.kind in PHONE_KINDS) post(n)
            }
        }

        val state = plans.state.first()
        val quotes = db.market().observeQuotes().first().associateBy { it.instrumentKey }
        for (v in state.plans) {
            if (v.openQty <= 0) continue
            val id = v.entity.id
            val label = "Plan #$id ${v.instrument.label}"
            // From daily candles: an exit condition already met.
            val expected = v.evaluation.expected
            if (v.evaluation.compliance == Compliance.OPEN && expected != null) {
                val kind = when (expected.reason) {
                    ExitReason.STOP_LOSS -> ExitAlerts.Kind.STOP_LOSS
                    ExitReason.TARGET_1_FALLBACK -> ExitAlerts.Kind.T1_FALLBACK
                    ExitReason.TARGET_2 -> ExitAlerts.Kind.TARGET_2
                }
                add(NotificationEntity(atMillis = nowMillis, kind = "PLAN_EXIT", title = "$label: ${kind.label}",
                    body = "Exit condition met on daily prices; rule price ${IndianFormat.price(expected.price)}. ${v.evaluation.explanation}",
                    dedupeKey = "plan:$id:${kind.name}", tradePlanId = id))
            }
            // From the latest price.
            // Only prices from after the plan was entered: an older quote says nothing about this plan.
            val q = quotes[v.instrument.key]?.takeIf { it.asOfMillis >= v.plan.entryTime.toEpochMilli() } ?: continue
            val t1Reached = v.evaluation.reachedT1 || db.notifications().countKey("plan:$id:${ExitAlerts.Kind.T1_REACHED.name}") > 0
            val a = ExitAlerts.check(v.plan, Paise(q.lastPaise), t1Reached) ?: continue
            add(NotificationEntity(atMillis = nowMillis, kind = "PLAN_EXIT", title = "$label: ${a.kind.label}",
                body = "Price ${IndianFormat.price(a.price)} (${q.source}) vs level ${IndianFormat.price(a.level)}. ${a.action}",
                dedupeKey = "plan:$id:${a.kind.name}", tradePlanId = id))
        }

        triggeredAlerts(quotes, nowMillis).forEach { a ->
            withContext(NonCancellable) { if (db.priceAlerts().markFired(a.id, nowMillis) == 1) add(notification(a, quotes, nowMillis)) }
        }

        // Trend rule: once per cross and position direction (see TrendAlerts), from daily closes only.
        trend()?.let { TrendAlerts.of(it) { x -> IndianFormat.price(Paise.ofRupees(x)) } }?.let { a ->
            add(NotificationEntity(atMillis = nowMillis, kind = TREND_ALERT, title = a.title, body = a.body, dedupeKey = a.key))
        }

        // The owner's exit price: once per day and level, from finished days only (see ClosingRules).
        closing()?.let { ClosingRules.alerts(it, IndianFormat::price) }.orEmpty().forEach { a ->
            add(NotificationEntity(atMillis = nowMillis, kind = CLOSE_ALERT, title = a.title, body = a.body, dedupeKey = a.key))
        }

        // News published in the last 24 hours, once each, in the app only.
        val labels = newsLabels()
        db.announcements().observeTop(10).first().filter { nowMillis - it.publishedAtMillis in 0..DAY && worthAlert(it, labels, nowMillis) }.forEach { n ->
            add(NotificationEntity(atMillis = n.publishedAtMillis, kind = "NEWS", title = n.title, body = n.source, dedupeKey = "news:${n.id}"))
        }
        // Old news alerts are pruned; plan alerts are kept, since their keys stop repeats while a plan is open.
        db.notifications().deleteNewsBefore(nowMillis - 90 * DAY)

        created
    }

    /** Routine headlines stay out of the alerts; one just fetched gets a moment to be labelled; without a label it alerts as usual. */
    private fun worthAlert(n: AnnouncementEntity, labels: Map<String, NewsLabel>?, nowMillis: Long): Boolean {
        if (labels == null) return true
        return labels[n.id]?.important ?: (nowMillis - n.fetchedAtMillis >= LABEL_WAIT_MS)
    }

    /**
     * Leg-linked price alerts: first flags alerts whose leg was closed or changed (audited, kept visible,
     * never fired), then returns each remaining alert whose price condition is met.
     */
    private suspend fun triggeredAlerts(quotes: Map<String, QuoteEntity>, nowMillis: Long): List<LegAlert> {
        val dao = db.priceAlerts()
        val open = db.transactions().all().filter { !it.voided && it.source != SAMPLE }.groupBy { it.instrumentKey }
            .mapValues { (_, r) -> r.sumOf { if (it.side == "BUY") it.quantity else -it.quantity } }.filterValues { it != 0 }
        val active = dao.active().filter { it.orphanedAtMillis == null }
        val core = active.map { it.toLegAlert() }
        val orphans = LegAlerts.orphans(core, open)
        orphans.forEach { (id, why) -> dao.flagOrphan(id, why, nowMillis) }
        val byId = active.associateBy { it.id }
        // Only a quote taken after the alert was set can fire it: an older price says nothing about a crossing since.
        val live = core.filter {
            val row = byId.getValue(it.id)
            it.id !in orphans && row.firedAtMillis == null && (quotes[it.watchKey]?.asOfMillis ?: 0) >= row.createdAtMillis
        }
        val prices = quotes.mapValues { Paise(it.value.lastPaise) }
        return LegAlerts.triggered(live, prices)
    }

    private fun notification(a: LegAlert, quotes: Map<String, QuoteEntity>, nowMillis: Long): NotificationEntity {
        val q = quotes.getValue(a.watchKey)
        val leg = runCatching { TradePlanRepository.instrumentFromKey(a.legKey).label }.getOrDefault(a.legKey)
        val title = "$leg: HAL ${if (a.above) "above" else "below"} ${IndianFormat.price(a.level)}"
        return NotificationEntity(atMillis = nowMillis, kind = PRICE_ALERT, title = title,
            body = "Price ${IndianFormat.price(Paise(q.lastPaise))} (${q.source}). Alert linked to your $leg position.", dedupeKey = "price:${a.id}")
    }

    private fun PriceAlertEntity.toLegAlert() =
        LegAlert(id, legKey, watchKey, direction == "ABOVE", Paise(levelPaise), legQuantityAtCreate)

    private fun post(n: NotificationEntity) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Trade plan alerts", NotificationManager.IMPORTANCE_HIGH))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP }
        val pi = open?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(n.title)
            .setContentText(n.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(n.dedupeKey.hashCode(), notification) }
    }

    companion object {
        const val CHANNEL = "plan_alerts"
        const val PRICE_ALERT = "PRICE_ALERT"
        const val TREND_ALERT = "TREND_ALERT"
        const val CLOSE_ALERT = "CLOSE_ALERT"
        private val PHONE_KINDS = setOf("PLAN_EXIT", PRICE_ALERT, TREND_ALERT, CLOSE_ALERT)
        private const val DAY = 24 * 3600 * 1000L
        private const val LABEL_WAIT_MS = 120_000L
    }
}
