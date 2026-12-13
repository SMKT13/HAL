package `in`.smkt.vimana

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

    @Test fun tappingAStrikePrefillsAPutLeg() {
        val chain = listOf(row(near, 4400, 1, 1), row(near, 4500, 1, 2), row(near, 4600, 1, 3)).toChain()!!
        var got: Prefill? = null
        rule.setContent { MaterialTheme { androidx.compose.foundation.layout.Column { ChainTable(chain) { got = it } } } }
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

    @Test fun chartRangesIncludeFiveDaySixMonthFiveYear() {
        assertEquals(listOf("1D", "5D", "1M", "3M", "6M", "1Y", "5Y"), ChartRange.entries.map { it.label })
    }
}
