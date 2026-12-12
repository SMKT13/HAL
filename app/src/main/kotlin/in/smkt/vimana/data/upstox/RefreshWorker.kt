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
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Background refresh every 15 minutes (the WorkManager minimum) during NSE hours on weekdays.
 * Outside market hours it does nothing, so it costs almost no battery or data.
 */
class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as VimanaApp).container
        if (!isWorkWindow(ZonedDateTime.now(IST))) return Result.success()
        c.refreshNow(includeSlow = false)
        return Result.success()
    }

    companion object {
        private const val NAME = "market-refresh"
        private val WORK_FROM: LocalTime = LocalTime.parse("08:15")
        /** End of the post-market briefing window. */
        private val WORK_TO: LocalTime = LocalTime.parse("16:30")

        /** Background refresh window: from 08:30 so the pre-market signal can be issued, until 15:45. */
        fun isWorkWindow(t: ZonedDateTime): Boolean =
            t.dayOfWeek != DayOfWeek.SATURDAY && t.dayOfWeek != DayOfWeek.SUNDAY &&
                !t.toLocalTime().isBefore(WORK_FROM) && !t.toLocalTime().isAfter(WORK_TO)

        fun isMarketWindow(t: ZonedDateTime): Boolean =
            t.dayOfWeek != DayOfWeek.SATURDAY && t.dayOfWeek != DayOfWeek.SUNDAY &&
                !t.toLocalTime().isBefore(LocalTime.of(9, 0)) && !t.toLocalTime().isAfter(LocalTime.of(15, 45))

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}
