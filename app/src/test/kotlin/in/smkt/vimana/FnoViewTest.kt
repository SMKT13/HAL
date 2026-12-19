package `in`.smkt.vimana

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.OptionChainRowEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.ui.analysis.ChainTable
import `in`.smkt.vimana.ui.analysis.Prefill
import `in`.smkt.vimana.ui.analysis.analysisStateFlow
import `in`.smkt.vimana.data.db.toChain
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(qualifiers = "w411dp-h2400dp")
class FnoViewTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var db: VimanaDatabase
    private val today = LocalDate.now(IST)
    private val near = today.plusDays(10)
    private val next = today.plusDays(40)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() = db.close()

    private fun row(exp: LocalDate, strike: Long, asOf: Long, callOi: Long) = OptionChainRowEntity("HAL", exp.toEpochDay(), asOf, strike * 100, 450_000, 150,
        1_000, callOi, 10, 5, 0.3, 2_000, 900, -5, 4, 0.32, "test")

    @Test fun expiryChoiceSwitchesChainAndBasisFuture() = runTest {
        db.derivatives().upsertChain(listOf(row(near, 4500, 1, 100), row(near, 4500, 2, 111), row(next, 4500, 1, 222)))
        db.market().upsertQuotes(listOf(
            QuoteEntity(`in`.smkt.vimana.core.market.MarketKeys.SPOT, 450_000, 445_000, null, null, null, "test", 1),
            QuoteEntity("HAL:FUTURE:$near", 452_000, null, null, null, null, "test", 1),
            QuoteEntity("HAL:FUTURE:$next", 456_000, null, null, null, null, "test", 1),
        ))
        val pick = MutableStateFlow<LocalDate?>(null)
        val first = analysisStateFlow(db, flowOf(ChartRange.M3), pick).first()
        assertEquals(listOf(near, next), first.expiries)
        assertEquals(near, first.expiry)
        assertEquals(111L, first.chain!!.rows.single().callOi) // latest snapshot only
        assertEquals(2_000L, first.derivatives!!.basis!!.value)
        pick.value = next
        val second = analysisStateFlow(db, flowOf(ChartRange.M3), pick).first()
        assertEquals(next, second.expiry)
        assertEquals(222L, second.chain!!.rows.single().callOi)
        assertEquals(6_000L, second.derivatives!!.basis!!.value)
        pick.value = today.plusDays(400) // no longer stored: falls back to nearest
        assertEquals(near, analysisStateFlow(db, flowOf(ChartRange.M3), pick).first().expiry)
    }

    @Test fun anExpiryThatHasPassedDropsOffAtMidnightWithoutReopening() = runTest {
        // Review 2026-12-18: the date was read once when the screen opened, so after an expiry day the Market tab (and Ask)
        // kept showing the expired chain until the app was restarted. One collector, the date moves on, the chain follows.
        db.derivatives().upsertChain(listOf(row(near, 4500, 1, 100), row(next, 4500, 1, 222)))
        val dates = MutableStateFlow(near) // expiry day itself: still listed
        val flow = analysisStateFlow(db, flowOf(ChartRange.M3), dates = dates)
        val after = flow
            .onEach { if (it.expiries == listOf(near, next)) dates.value = near.plusDays(1) }
            .first { it.expiries != listOf(near, next) }
        assertEquals(listOf(next), after.expiries)
        assertEquals(next, after.expiry)
        assertEquals(222L, after.chain!!.rows.single().callOi)
    }

    @Test fun peersYearChangeKeepsMeasuringFromAYearBeforeToday() = runTest {
        // Same review finding for the peers table: its 1Y change kept the base close of the day the screen opened.
        val t0 = LocalDate.of(2026, 12, 13)
        fun bar(d: LocalDate, close: Double) = `in`.smkt.vimana.data.db.CandleEntity(`in`.smkt.vimana.core.market.MarketKeys.SPOT, "1d",
            d.atStartOfDay(IST).toInstant().toEpochMilli(), close, close, close, close, 1, null, "test", 0)
        db.market().upsertCandles(listOf(bar(t0.minusDays(366), 4400.0), bar(t0.plusDays(30).minusDays(366), 5000.0)))
        db.market().upsertQuotes(listOf(QuoteEntity(`in`.smkt.vimana.core.market.MarketKeys.SPOT, 550_000, 500_000, null, null, null, "test", 1)))
        val dates = MutableStateFlow(t0)
        val hal = { v: `in`.smkt.vimana.data.PeersView -> v.rows.single { it.isHal }.yearPct }
        val later = `in`.smkt.vimana.data.PeersData.flow(db, dates)
            .onEach { if (hal(it) == 25.0) dates.value = t0.plusDays(30) }
            .first { hal(it) != 25.0 }
        assertEquals(10.0, hal(later)!!, 1e-9) // 5,500 against the 5,000 close a year before the new day
    }

    @Test fun historyStudiesAreNotWorkedOutAgainOnEveryLiveQuote() = runTest {
        // Review finding (1.8.0): typical moves and the past-days study were rebuilt in the screen's combine, which the
        // live feed fires every second. They now come from the daily bars, so a new quote keeps the same objects.
        val days = generateSequence(LocalDate.of(2024, 1, 2)) { it.plusDays(1) }.filter { it.dayOfWeek.value <= 5 }.take(300).toList()
        db.market().upsertCandles(days.mapIndexed { i, d ->
            val c = 100.0 + (i % 7)
            `in`.smkt.vimana.data.db.CandleEntity(`in`.smkt.vimana.core.market.MarketKeys.SPOT, "1d",
                d.atStartOfDay(IST).toInstant().toEpochMilli(), c, c + 1, c - 1, c, 1_000, null, "test", 0)
        })
        fun quote(ltp: Long) = QuoteEntity(`in`.smkt.vimana.core.market.MarketKeys.SPOT, ltp, 500_000, null, null, null, "test", ltp)
        db.market().upsertQuotes(listOf(quote(510_000)))
        val seen = mutableListOf<`in`.smkt.vimana.ui.analysis.AnalysisState>()
        analysisStateFlow(db, flowOf(ChartRange.M3))
            .onEach { if (it.moves != null) { seen += it; if (seen.size == 1) db.market().upsertQuotes(listOf(quote(520_000))) } }
            .first { seen.size >= 2 }
        org.junit.Assert.assertNotNull(seen[1].pastDays)
        org.junit.Assert.assertSame(seen[0].moves, seen[1].moves)
        org.junit.Assert.assertSame(seen[0].pastDays, seen[1].pastDays)
    }

    @Test fun tappingAStrikePrefillsAPutLeg() {
        val chain = listOf(row(near, 4400, 1, 1), row(near, 4500, 1, 2), row(near, 4600, 1, 3)).toChain()!!
        var got: Prefill? = null
        // In the app the chain sits in the scrolling Market list; the test gives it the same scrolling parent.
        rule.setContent { MaterialTheme { Scrolling { ChainTable(chain) { got = it } } } }
        rule.onNodeWithText("Show option chain", substring = true).performClick()
        rule.onNodeWithContentDescription("Strike 4,500.00, at the money", substring = true).performScrollTo().performClick()
        rule.onNodeWithText("Put (PE)").performClick()
        val p = got!!
        assertEquals("PE", p.draft.type)
        assertEquals(near.toString(), p.draft.expiry)
        assertEquals("4500", p.draft.strike)
        assertEquals("150", p.draft.quantity)
        assertEquals(2_000L, p.ltp!!.value)
    }

    @Test fun chainShowsStrikesNearTheMoneyUntilAllAreAsked() {
        // 20 strikes from 4,000 to 4,950; the underlying is 4,500, so ATM is 4,500.
        val chain = (0 until 20).map { row(near, 4_000L + it * 50, 1, 100L + it) }.toChain()!!
        rule.setContent { MaterialTheme { Scrolling { ChainTable(chain) { } } } }
        rule.onNodeWithText("Show option chain", substring = true).performClick()
        val strikes = { rule.onAllNodesWithContentDescription("Strike ", substring = true).fetchSemanticsNodes().size }
        assertEquals(13, strikes()) // 6 either side of the money
        rule.onNodeWithContentDescription("Strike 4,500.00, at the money").assertExists()
        rule.onNodeWithContentDescription("Strike 4,000.00").assertDoesNotExist()
        rule.onNodeWithText("All 20 strikes").performClick()
        assertEquals(20, strikes())
        // The wide view keeps every column (change in OI and IV too) for the same strikes.
        rule.onNodeWithText("All columns").performClick()
        rule.onAllNodesWithText("Chg").assertCountEquals(2)
        assertEquals(20, strikes())
    }

    @Composable
    private fun Scrolling(content: @Composable () -> Unit) =
        androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) { content() }

    @Test fun chartRangesIncludeFiveDaySixMonthFiveYear() {
        assertEquals(listOf("1D", "5D", "1M", "3M", "6M", "1Y", "5Y"), ChartRange.entries.map { it.label })
    }
}
