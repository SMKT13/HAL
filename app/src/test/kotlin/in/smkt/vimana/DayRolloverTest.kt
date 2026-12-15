package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PortfolioRepository
import `in`.smkt.vimana.data.db.DailyMtmEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.istDates
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZonedDateTime

/** Screens left open overnight move to the new day (review finding #4). */
@RunWith(RobolectricTestRunner::class)
class DayRolloverTest {
    private lateinit var db: VimanaDatabase
    private val day = LocalDate.of(2026, 12, 15)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java)
            .allowMainThreadQueries().build()
    }
    @After fun tearDown() = db.close()

    @Test fun portfolioFollowsTheDateWithoutBeingReopened() = runTest {
        val dates = MutableStateFlow(day)
        val repo = PortfolioRepository(db, SettingsRepository(ApplicationProvider.getApplicationContext()), dates)
        db.dailyMtm().upsert(DailyMtmEntity(day.plusDays(1).toEpochDay(), 12_300, null, 1))
        val before = repo.state.first()
        assertEquals(day, before.today)
        assertTrue("tomorrow's row is not in today's window", before.mtmHistory.isEmpty())
        dates.value = day.plusDays(1)
        val after = repo.state.first { it.today == day.plusDays(1) }
        assertEquals(1, after.mtmHistory.size)
    }

    @Test fun datesTickOverAtIstMidnight() = runTest {
        var clock = ZonedDateTime.of(2026, 12, 15, 23, 59, 0, 0, IST)
        val seen = istDates { clock.also { clock = it.plusMinutes(2) } }.take(2).toList()
        assertEquals(listOf(day, day.plusDays(1)), seen)
    }
}
