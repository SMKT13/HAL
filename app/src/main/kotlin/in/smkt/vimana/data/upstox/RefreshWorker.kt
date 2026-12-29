package `in`.smkt.vimana.data.upstox

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import `in`.smkt.vimana.VimanaApp
import `in`.smkt.vimana.data.IST
import kotlinx.coroutines.flow.first
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketHours
import java.time.LocalDate

/**
 * Background refresh every 15 minutes (the WorkManager minimum), 08:15 to 16:30 on NSE trading days.
 * On weekends, exchange holidays and outside that window it does nothing, so it costs almost no battery or data.
 */
class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as VimanaApp).container
        val holidays = c.settings.settings.first().holidays
        if (!isWorkWindow(ZonedDateTime.now(IST), holidays)) return Result.success()
        c.refreshNow(includeSlow = false)
        return Result.success()
    }

    companion object {
        private const val NAME = "market-refresh"
        private val WORK_FROM: LocalTime = LocalTime.parse("08:15")
        /** End of the post-market briefing window. */
        private val WORK_TO: LocalTime = LocalTime.parse("16:30")
        private val LIVE_FROM: LocalTime = LocalTime.of(9, 0)
        private val LIVE_TO: LocalTime = MarketHours.DERIVATIVES_CLOSE

        /** What Settings tells the owner, built from the windows above so the text can't drift from the schedule. */
        val scheduleText: String
            get() = "Refreshes about every 15 minutes from $WORK_FROM to $WORK_TO IST on NSE trading days, and streams live prices " +
                "from $LIVE_FROM to $LIVE_TO while the app is open."

        /**
         * Background refresh window: 08:15 (so the pre-market idea can be issued) to 16:30 (end of the
         * post-market briefing), on NSE trading days only. Until the holiday list is loaded
         * ([holidays] null), only weekends are skipped.
         */
        fun isWorkWindow(t: ZonedDateTime, holidays: Map<LocalDate, String>? = null): Boolean =
            MarketCalendar.isTradingDay(t.toLocalDate(), holidays) &&
                !t.toLocalTime().isBefore(WORK_FROM) && !t.toLocalTime().isAfter(WORK_TO)

        /** Live-feed window, 09:00 to 15:45 on NSE trading days (weekends only until the holiday list is loaded). */
        fun isMarketWindow(t: ZonedDateTime, holidays: Map<LocalDate, String>? = null): Boolean =
            MarketCalendar.isTradingDay(t.toLocalDate(), holidays) &&
                !t.toLocalTime().isBefore(LIVE_FROM) && !t.toLocalTime().isAfter(LIVE_TO)

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}
