package `in`.smkt.vimana

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.VimanaUi
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import `in`.smkt.vimana.ui.theme.VimanaTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sin

/**
 * Renders screens to PNG (app/build/screenshots) for visual review. Uses synthetic sample data,
 * clearly not market data. Only runs when -Dvimana.screenshots=true, so normal test runs stay fast.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var db: VimanaDatabase

    private fun enabled() = System.getProperty("vimana.screenshots") == "true"

    private fun render(
        theme: ThemeMode, name: String, tab: String? = null, scrollTo: String? = null, tap: String? = null,
        extra: suspend (AppContainer) -> Unit = {}, thenScrollTo: String? = null, alertsAllowed: Boolean = true, open: String? = null,
        thenTap: String? = null,
    ) {
        org.junit.Assume.assumeTrue(enabled())
        val app = ApplicationProvider.getApplicationContext<Application>()
        if (alertsAllowed) org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).build()
        val container = AppContainer(app) { db }
        runBlocking { container.settings.setShowExtras(true); seed(container); extra(container) }
        rule.setContent { VimanaTheme(theme) { VimanaUi(vimanaViewModelFactory(container)) } }
        // The app opens on Today; other tabs are reached by their bar label.
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Still to recover").fetchSemanticsNodes().isNotEmpty() }
        if (tab != null) { rule.onNodeWithText(tab).performClick(); rule.waitForIdle(); Thread.sleep(400); rule.waitForIdle() }
        if (tab == "Market") rule.waitUntil(10_000) { rule.onAllNodesWithText("Hindustan Aeronautics").fetchSemanticsNodes().isNotEmpty() }
        if (tab == "Market") rule.waitUntil(10_000) { rule.onAllNodesWithText("Your levels").fetchSemanticsNodes().isNotEmpty() }
        if (open != null) { rule.onNodeWithContentDescription(open).performClick(); rule.waitForIdle() }
        if (scrollTo != null) {
            scrollUntil(androidx.compose.ui.test.hasScrollAction(), androidx.compose.ui.test.hasText(scrollTo))
        }
        if (tap != null) {
            // Prefer a node that reacts to taps: the same words can also appear in a plain summary row above it.
            val clickable = rule.onAllNodes(androidx.compose.ui.test.hasText(tap, substring = true) and androidx.compose.ui.test.hasClickAction())
            val target = if (clickable.fetchSemanticsNodes().isNotEmpty()) clickable[0] else rule.onAllNodesWithText(tap, substring = true)[0]
            target.performClick(); rule.waitForIdle()
        }
        if (thenScrollTo != null) {
            scrollUntil(androidx.compose.ui.test.hasScrollAction() and androidx.compose.ui.test.hasScrollToIndexAction(),
                androidx.compose.ui.test.hasText(thenScrollTo, substring = true))
        }
        if (thenTap != null) { rule.onNodeWithText(thenTap).performClick(); rule.waitForIdle() }
        rule.mainClock.advanceTimeBy(1000)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("build/screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Scrolls to a card that may still be loading: tries until it is there, then lets the last failure show. */
    private fun scrollUntil(list: androidx.compose.ui.test.SemanticsMatcher, target: androidx.compose.ui.test.SemanticsMatcher) {
        fun scroll() = rule.onNode(list).performScrollToNode(target)
        runCatching { rule.waitUntil(10_000) { runCatching { scroll() }.isSuccess } }.onFailure { scroll() }
        rule.waitForIdle()
    }

    private suspend fun seed(c: AppContainer) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.of("Asia/Kolkata")
        // Over a year of daily bars, so the Market hero can show a 52-week range.
        var d = LocalDate.now(zone).minusDays(400)
        var price = 3620.0
        val candles = mutableListOf<CandleEntity>()
        var i = 0
        while (d <= LocalDate.now(zone)) {
            if (d.dayOfWeek.value <= 5) {
                val drift = 6.5 + 55 * sin(i / 9.0)
                val open = price
                val close = price + drift * 0.35 + (if (i % 3 == 0) -28.0 else 17.0)
                candles += CandleEntity(MarketKeys.SPOT, "1d", d.atTime(9, 15).atZone(zone).toInstant().toEpochMilli(),
                    open, maxOf(open, close) + 22, minOf(open, close) - 19, close, 2_100_000L + (i % 7) * 310_000L, null, "Sample", now)
                price = close; i++
            }
            d = d.plusDays(1)
        }
        db.market().upsertCandles(candles)
        // Nifty 50 on the same days, loosely following HAL, for the HAL against Nifty table.
        db.market().upsertCandles(candles.zipWithNext { a, b ->
            val n = 25_000.0 * (1 + (b.close / candles.first().close - 1) * 0.4 + 0.01 * kotlin.math.cos(b.timeMillis / 9e8))
            CandleEntity(MarketKeys.NIFTY_50, "1d", b.timeMillis, n, n * 1.004, n * 0.996, n, 0L, null, "Sample", now)
        })
        val last = (candles.last().close * 100).toLong()
        val prev = (candles[candles.size - 2].close * 100).toLong()
        // Today's 5-minute bars (sample) from 09:15 up to now, ending at the quoted price: day range and open.
        val open915 = LocalDate.now(zone).atTime(9, 15).atZone(zone)
        val bars = (java.time.Duration.between(open915, java.time.ZonedDateTime.now(zone)).toMinutes() / 5 + 1).coerceIn(0, 75).toInt()
        var o = prev / 100.0
        db.market().upsertCandles((0 until bars).map { k ->
            val c = prev / 100.0 + (last - prev) / 100.0 * (k + 1) / bars + if (k < bars - 1) 9 * sin(k / 3.0) else 0.0
            CandleEntity(MarketKeys.SPOT, "5m", open915.plusMinutes(5L * k).toInstant().toEpochMilli(),
                o, maxOf(o, c) + 4, minOf(o, c) - 4, c, 40_000L + k * 900L, null, "Sample", now).also { o = c }
        })
        val expiry = LocalDate.now(zone).plusDays(20)
        db.market().upsertQuotes(listOf(
            QuoteEntity(MarketKeys.SPOT, last, prev, 3_412_000, null, null, "Sample", now),
            QuoteEntity("HAL:FUTURE:$expiry", last + 1850, prev + 1600, 1_200_000, 9_500_000, 9_100_000, "Sample", now),
            QuoteEntity(MarketKeys.NIFTY_50, 2_598_440, 2_589_010, null, null, null, "Sample", now),
            QuoteEntity(MarketKeys.INDIA_VIX, 1_342, 1_391, null, null, null, "Sample", now),
        ))
        c.portfolio.import("""
            date,type,expiry,strike,side,quantity,price,lot_size
            ${LocalDate.now(zone).minusDays(5)},FUT,$expiry,,BUY,300,${"%.2f".format(candles[candles.size - 6].close)},150
            ${LocalDate.now(zone).minusDays(5)},PE,$expiry,4400,BUY,300,29.45,150
        """.trimIndent())
        val m1 = LocalDate.now(zone).minusMonths(2).withDayOfMonth(5)
        val m2 = LocalDate.now(zone).minusMonths(1).withDayOfMonth(6)
        c.portfolio.setCarriedForwardLoss(m1.minusDays(4), `in`.smkt.vimana.core.money.Paise.of("185000"), "sample")
        c.portfolio.import("""
            date,type,expiry,strike,side,quantity,price,lot_size,charges
            $m1,FUT,$expiry,,BUY,150,4400,150,60
            ${m1.plusDays(3)},FUT,$expiry,,SELL,150,4610,150,60
            $m2,FUT,$expiry,,BUY,150,4700,150,60
            ${m2.plusDays(2)},FUT,$expiry,,SELL,150,4660,150,60
        """.trimIndent())
        seedSignals(candles, expiry, now)
    }

    /** Ideas tab sample: the future's previous day, a chain snapshot and the day's issued signals. */
    private suspend fun seedSignals(candles: List<CandleEntity>, expiry: LocalDate, now: Long) {
        val zone = ZoneId.of("Asia/Kolkata")
        val futKey = "HAL:FUTURE:$expiry"
        val prior = candles.filter { java.time.Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() < LocalDate.now(zone) }
        val y = prior.last()
        db.market().upsertCandles(listOf(y.copy(instrumentKey = futKey, open = y.open + 18, high = y.high + 18, low = y.low + 18, close = y.high + 10)))
        val atm = ((y.close / 100).toLong() * 100)
        // Sample chain values (clearly not market data) so the chain shows prices, OI bars and in-the-money shading.
        db.derivatives().upsertChain((-3..3).map { k ->
            val strike = (atm + k * 50).toDouble()
            val call = maxOf(0.0, y.close - strike) + 42 - kotlin.math.abs(k) * 6
            val put = maxOf(0.0, strike - y.close) + 42 - kotlin.math.abs(k) * 6
            `in`.smkt.vimana.data.db.OptionChainRowEntity("HAL", expiry.toEpochDay(), now, (atm + k * 50) * 100, (y.close * 100).toLong(), 150,
                (call * 100).toLong(), 60_000L + (k + 3) * 28_500L, (k * 4_350L), 9_000L, 0.24 + kotlin.math.abs(k) * 0.004,
                (put * 100).toLong(), 60_000L + (3 - k) * 24_000L, (-k * 3_150L), 8_000L, 0.25 + kotlin.math.abs(k) * 0.004, "Sample")
        })
        val fut = `in`.smkt.vimana.core.market.Instrument("HAL", `in`.smkt.vimana.core.market.InstrumentType.FUTURE, expiry, lotSize = 150)
        val core = { k: String -> (prior + listOf(y.copy(instrumentKey = futKey, close = y.high + 10))).filter { it.instrumentKey == k }.map {
            `in`.smkt.vimana.core.market.Candle(java.time.Instant.ofEpochMilli(it.timeMillis), it.open, maxOf(it.high, it.close), it.low, it.close, it.volume)
        } }
        val strikes = (-3..3).map { `in`.smkt.vimana.core.money.Paise((atm + it * 50) * 100) }
        val b = `in`.smkt.vimana.core.signals.PreMarketPlan.build(0, fut, core(futKey), core(MarketKeys.SPOT), java.time.Instant.now(), strikes = strikes)
        val issued = LocalDate.now(zone).atTime(8, 45).atZone(zone).toInstant().toEpochMilli()
        listOfNotNull(b.signal, b.optionSignal).forEach { s ->
            db.signals().insert(`in`.smkt.vimana.data.db.SignalEntity(
                ruleVersion = s.rules.id, source = s.source.name, validity = s.validity.name, underlying = "HAL", instrumentType = s.instrument.type.name,
                expiryEpochDay = expiry.toEpochDay(), strikePaise = s.instrument.strike?.value, lotSize = 150, side = s.side.name,
                entryLowPaise = s.entryLow.value, entryHighPaise = s.entryHigh.value, stopPaise = s.stop.value, target1Paise = s.target1.value,
                target2Paise = s.target2.value, issuedAtMillis = issued, tradeEpochDay = LocalDate.now(zone).toEpochDay(), regime = s.regime,
                reason = s.reason, levelSide = if (s.isOption) s.levelSide.name else null,
            ))
        }
    }

    @After fun tearDown() { if (::db.isInitialized) db.close() }

    @Test fun todayAlertsBlockedDark() = render(ThemeMode.DARK, "today-alerts-blocked-dark", alertsAllowed = false)
    @Test fun analysisDark() = render(ThemeMode.DARK, "analysis-dark", "Market")
    @Test fun analysisLight() = render(ThemeMode.LIGHT, "analysis-light", "Market")
    @Test fun analysisAmoled() = render(ThemeMode.AMOLED, "analysis-amoled", "Market")
    @Config(qualifiers = "w393dp-h1900dp-xxhdpi")
    @Test fun portfolioDark() = render(ThemeMode.DARK, "portfolio-dark", "Position")
    @Test fun portfolioExpandedDark() = render(ThemeMode.DARK, "portfolio-expanded-dark", "Position",
        scrollTo = "Holdings", tap = "lots bought at")
    @Test fun riskDark() = render(ThemeMode.DARK, "portfolio-risk-dark", "Position", scrollTo = "Position details", tap = "Position details", thenScrollTo = "Net theta")
    @Config(qualifiers = "w393dp-h1900dp-xxhdpi")
    @Test fun journalDark() = render(ThemeMode.DARK, "journal-dark", "Journal", extra = ::seedJournal)

    @Test fun journalLight() = render(ThemeMode.LIGHT, "journal-light", "Journal", extra = { seedJournal(it); seedPace(it) })
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun journalNarrowDark() = render(ThemeMode.DARK, "journal-320-dark", "Journal", extra = { seedJournal(it); seedPace(it) })
    @Config(qualifiers = "w393dp-h1900dp-xxhdpi")
    @Test fun journalDaysDark() = render(ThemeMode.DARK, "journal-days-dark", "Journal", tap = "Day calendar", extra = ::seedJournal)

    /** A few more round trips last month, two of them tagged, so the calendar and costs have something to show. */
    private suspend fun seedJournal(c: AppContainer) {
        val zone = ZoneId.of("Asia/Kolkata")
        val m = LocalDate.now(zone).minusMonths(1)
        val exp = LocalDate.now(zone).plusMonths(1).withDayOfMonth(25)
        val days = listOf(9 to (4650 to 4700), 12 to (4700 to 4620), 13 to (4610 to 4630), 16 to (4640 to 4560), 20 to (4570 to 4655))
        c.portfolio.import("date,type,expiry,strike,side,quantity,price,lot_size,charges\n" + days.joinToString("\n") { (d, px) ->
            "${m.withDayOfMonth(d)},FUT,$exp,,BUY,150,${px.first},150,60\n${m.withDayOfMonth(d)},FUT,$exp,,SELL,150,${px.second},150,60"
        })
        val closes = c.database.transactions().observeActive().first().filter { it.side == "SELL" && it.expiryEpochDay == exp.toEpochDay() }
            .sortedBy { it.tradeEpochDay }
        c.database.tradeTags().setWithAudit(closes[1].id, "NO_STOP", true, 1)
        c.database.tradeTags().setWithAudit(closes[3].id, "NO_STOP", true, 1)
        c.database.tradeTags().setWithAudit(closes[3].id, "AVERAGED_LOSER", true, 1)
        c.database.tradeTags().setWithAudit(closes[4].id, "FOLLOWED_PLAN", true, 1)
    }
    @Test fun portfolioLight() = render(ThemeMode.LIGHT, "portfolio-light", "Position")
    @Test fun planDark() = render(ThemeMode.DARK, "plan-dark")
    @Test fun planLight() = render(ThemeMode.LIGHT, "plan-light")
    @Test fun marketZonesDark() = render(ThemeMode.DARK, "market-zones-dark", "Market", scrollTo = "Support and resistance", tap = "Support and resistance", thenScrollTo = "Price zones")
    @Test fun sizeTradeDark() = render(ThemeMode.DARK, "size-trade-dark", "Position", scrollTo = "Size a new trade", tap = "Size a new trade",
        thenScrollTo = "Loss at your stop")
    @Test fun analysisScrolledDark() = render(ThemeMode.DARK, "analysis-scrolled-dark", "Market", scrollTo = "Indicators", tap = "Indicators", thenScrollTo = "RSI")
    /** Made-up exit levels near the sample prices, a few made-up rules and a target month. */
    private suspend fun seedStory(c: AppContainer) {
        val close = db.market().candles(MarketKeys.SPOT, "1d").last().close
        val day = java.time.LocalDate.now(ZoneId.of("Asia/Kolkata"))
        c.settings.setClosingLevels(`in`.smkt.vimana.core.strategy.ClosingLevels(Paise.ofRupees((close * 0.98).toLong()),
            Paise.ofRupees((close * 1.1).toLong()), Paise.ofRupees((close * 1.02).toLong()), day))
        c.settings.setMyRules("1. Two lots at most.\n2. One put for every lot.\n3. No other HAL trades.")
        c.settings.setRecoveryTarget(day.plusMonths(6).toEpochDay())
    }
    /** 1.24.0: every way out on Position, the recovery page, Journal's result line and What if HAL moves. */
    @Config(qualifiers = "w393dp-h1900dp-xxhdpi")
    @Test fun exitDark() = render(ThemeMode.DARK, "exit-dark", "Position", extra = ::seedStory)
    @Test fun exitLight() = render(ThemeMode.LIGHT, "exit-light", "Position", extra = ::seedStory)
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun exitNarrowDark() = render(ThemeMode.DARK, "exit-320-dark", "Position", extra = ::seedStory)
    @Test fun exitHitDark() = render(ThemeMode.DARK, "exit-hit-dark", "Position", scrollTo = "Your exit", extra = {
        seedStory(it)
        val s = it.settings.settings.first().closingLevels!!
        it.settings.setClosingLevels(s.copy(exitBelow = Paise.ofRupees((s.exitBelow!!.rupees * 1.05).toLong()), stepUpAbove = null, exitAfterStepUp = null,
            setOn = s.setOn.minusDays(4)))
    })
    @Test fun recoveryDark() = render(ThemeMode.DARK, "recovery-dark", tap = "Still to recover", thenScrollTo = "Loss recovery", extra = ::seedAhead)
    @Test fun recoveryLight() = render(ThemeMode.LIGHT, "recovery-light", tap = "Still to recover", thenScrollTo = "Loss recovery", extra = ::seedAhead)
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun recoveryNarrowDark() = render(ThemeMode.DARK, "recovery-320-dark", tap = "Still to recover", thenScrollTo = "Loss recovery", extra = ::seedAhead)
    @Test fun journalStoryDark() = render(ThemeMode.DARK, "journalStory-dark", "Journal", extra = ::seedHistory)
    @Test fun journalStoryLight() = render(ThemeMode.LIGHT, "journalStory-light", "Journal", extra = ::seedHistory)
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun journalStoryNarrowDark() = render(ThemeMode.DARK, "journalStory-320-dark", "Journal", extra = ::seedHistory)
    @Test fun whatIfDark() = render(ThemeMode.DARK, "whatIf-dark", "Position", scrollTo = "What if HAL moves", tap = "What if HAL moves", thenScrollTo = "HAL", extra = ::seedAhead)
    @Test fun whatIfLight() = render(ThemeMode.LIGHT, "whatIf-light", "Position", scrollTo = "What if HAL moves", tap = "What if HAL moves", thenScrollTo = "HAL", extra = ::seedAhead)
    @Config(qualifiers = "w320dp-h1900dp-xxhdpi")
    @Test fun whatIfNarrowDark() = render(ThemeMode.DARK, "whatIf-320-dark", "Position", scrollTo = "What if HAL moves", tap = "What if HAL moves", thenScrollTo = "HAL", extra = ::seedAhead)
    private suspend fun seedAhead(c: AppContainer) { seedStory(c); seedHistory(c) }
    @Test fun planRecoveryDark() = render(ThemeMode.DARK, "plan-recovery-dark", tap = "Still to recover", thenScrollTo = "How you got here")
    @Test fun marketSessionLight() = render(ThemeMode.LIGHT, "market-session-light", "Market", scrollTo = "Futures, Nifty and VIX", tap = "Futures, Nifty and VIX",
        thenScrollTo = "Latest prices")
    @Test fun settingsDark() = render(ThemeMode.DARK, "settings-dark", open = "Settings")
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun settingsNarrowLight() = render(ThemeMode.LIGHT, "settings-320-light", open = "Settings")
    @Test fun settingsAiDark() = render(ThemeMode.DARK, "settings-ai-dark", open = "Settings", tap = "Gemini and privacy")
    @Test fun widget() {
        org.junit.Assume.assumeTrue(enabled())
        val app = ApplicationProvider.getApplicationContext<Application>()
        val at = java.time.LocalDate.of(2026, 12, 24).atTime(13, 40).atZone(ZoneId.of("Asia/Kolkata"))
        fun text(last: Double, previous: Double, mine: Boolean, open: Double): `in`.smkt.vimana.core.widget.WidgetText {
            var p = open
            val wobble = kotlin.random.Random(7) // sample prices, the same on every run
            val bars = (0 until 53).map { i ->
                val from = p
                p += (last - p) / (53 - i) + (wobble.nextDouble() - 0.5) * 14
                `in`.smkt.vimana.core.market.Candle(at.toLocalDate().atTime(9, 15).plusMinutes(i * 5L).atZone(at.zone).toInstant(),
                    from, maxOf(from, p) + 1, minOf(from, p) - 1, p, 10)
            }
            val chart = `in`.smkt.vimana.core.widget.WidgetChart.of(bars, at.toLocalDate(), last, at, previous)
            return `in`.smkt.vimana.core.widget.WidgetTexts.build(Paise.ofRupees(last), Paise.ofRupees(previous), at, at, mine,
                Paise.of("-12500"), Paise.of("159740"), chart = chart)
        }
        val dm = app.resources.displayMetrics
        fun picture(t: `in`.smkt.vimana.core.widget.WidgetText, width: Int, height: Int): Bitmap {
            val size = `in`.smkt.vimana.widget.WidgetSize(width, height)
            val w = (width * dm.density).toInt(); val h = (height * dm.density).toInt()
            val v = `in`.smkt.vimana.widget.VimanaWidget.render(app, t, size).apply(app, android.widget.FrameLayout(app))
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        fun save(b: Bitmap, name: String) = File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val up = text(4980.35, 4900.0, false, 4912.0)
        val down = text(5678.0, 5727.25, false, 5720.0)
        save(picture(up, 330, 160), "widget_preview.png") // res/drawable-xxhdpi/widget_preview.png is this picture

        val gap = (16 * dm.density).toInt()
        val shots = listOf(
            listOf(picture(up, 340, 160)), listOf(picture(down, 340, 160)), listOf(picture(text(5678.0, 5727.25, true, 5720.0), 340, 160)),
            listOf(picture(down, 162, 170), picture(text(5678.0, 5727.25, true, 5720.0), 162, 170)),
            listOf(picture(down, 250, 110)), listOf(picture(down, 162, 100)),
        )
        val out = Bitmap.createBitmap((340 * dm.density).toInt() + 2 * gap, shots.sumOf { it[0].height + gap } + gap, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.rgb(0x2B, 0x3A, 0x55)) // stands in for a wallpaper
        var y = gap
        shots.forEach { row ->
            row.fold(gap) { x, b -> canvas.drawBitmap(b, x.toFloat(), y.toFloat(), null); x + b.width + gap }
            y += row[0].height + gap
        }
        save(out, "widget.png")
        val icon = app.getDrawable(R.mipmap.ic_launcher)!!
        save(Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888).also { icon.setBounds(0, 0, 432, 432); icon.draw(android.graphics.Canvas(it)) }, "icon.png")
    }

    @Test fun askDark() = render(ThemeMode.DARK, "ask-dark", "Ask")
    @Test fun marketFoldedDark() = render(ThemeMode.DARK, "market-company-dark", "Market", tap = "Company", thenScrollTo = "Shareholding and order book")
    @Config(qualifiers = "w393dp-h2400dp-xxhdpi")
    @Test fun signalsDark() = render(ThemeMode.DARK, "signals-dark", "Ideas")
    @Config(qualifiers = "w393dp-h2400dp-xxhdpi")
    @Test fun ideasRecordDark() = render(ThemeMode.DARK, "ideas-record-dark", "Ideas", tap = "Track record")
    @Config(qualifiers = "w393dp-h2400dp-xxhdpi")
    @Test fun ideasToolsDark() = render(ThemeMode.DARK, "ideas-tools-dark", "Ideas", tap = "Tools")

    /** Narrow phone: label/value rows must not squeeze their labels (1.6.1 phone report). */
    @Config(qualifiers = "w320dp-h700dp-xxhdpi")
    @Test fun briefingInputsNarrowDark() = render(ThemeMode.DARK, "briefing-inputs-320-dark", "Ideas", scrollTo = "Your open positions", extra = ::seedPeers)

    @Test fun briefingInputsDark() = render(ThemeMode.DARK, "briefing-inputs-dark", "Ideas", scrollTo = "Your open positions", extra = ::seedPeers)

    @Config(qualifiers = "w320dp-h700dp-xxhdpi")
    @Test fun portfolioRiskNarrowDark() = render(ThemeMode.DARK, "portfolio-risk-320-dark", "Position", scrollTo = "Position details", tap = "Position details", thenScrollTo = "Net theta")

    // 1.7.0 desk look: every main screen at the narrowest supported phone width in all three themes, plus a tablet.
    // 1.8.0: the price history card on Market and the recovery pace check on Today.
    @Config(qualifiers = "w320dp-h2400dp-xxhdpi")
    @Test fun marketHistoryNarrowDark() = render(ThemeMode.DARK, "market-history-320-dark", "Market", scrollTo = "Price history",
        tap = "Price history", thenScrollTo = "Monthly returns")
    @Config(qualifiers = "w393dp-h2400dp-xxhdpi")
    @Test fun marketHistoryLight() = render(ThemeMode.LIGHT, "market-history-light", "Market", scrollTo = "Price history",
        tap = "Price history", thenScrollTo = "Monthly returns")
    @Config(qualifiers = "w320dp-h2400dp-xxhdpi")
    @Test fun ideasPastDaysNarrowDark() = render(ThemeMode.DARK, "ideas-past-days-320-dark", "Ideas", scrollTo = "What followed similar days",
        thenScrollTo = "Ideas stay paper-only")
    @Config(qualifiers = "w320dp-h1800dp-xxhdpi")
    @Test fun todayPaceNarrowDark() = render(ThemeMode.DARK, "today-pace-320-dark", tap = "Still to recover", thenScrollTo = "With 1 lot",
        extra = { it.settings.setRecoveryTarget(LocalDate.now().plusMonths(6).toEpochDay()) })
    // 1.9.0: exit and re-entry signal; since 1.16.0 one tap under Position.
    @Config(qualifiers = "w320dp-h1800dp-xxhdpi")
    @Test fun portfolioTrendNarrowDark() = render(ThemeMode.DARK, "portfolio-trend-320-dark", "Position", scrollTo = "Your exit", tap = "Trend rule",
        extra = { it.settings.setSizing(1_000_000_00, 100) },
        thenScrollTo = "Rule: long while")
    @Config(qualifiers = "w393dp-h1800dp-xxhdpi")
    @Test fun portfolioTrendLight() = render(ThemeMode.LIGHT, "portfolio-trend-light", "Position", scrollTo = "Your exit", tap = "Trend rule",
        thenScrollTo = "Rule: long while")

    @Config(qualifiers = "w320dp-h900dp-xxhdpi")
    @Test fun todayNarrowDark() = render(ThemeMode.DARK, "today-320-dark")
    @Config(qualifiers = "w320dp-h900dp-xxhdpi")
    @Test fun todayNarrowLight() = render(ThemeMode.LIGHT, "today-320-light")
    @Config(qualifiers = "w320dp-h900dp-xxhdpi")
    @Test fun todayNarrowAmoled() = render(ThemeMode.AMOLED, "today-320-amoled")
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun portfolioNarrowDark() = render(ThemeMode.DARK, "portfolio-320-dark", "Position")
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun portfolioNarrowLight() = render(ThemeMode.LIGHT, "portfolio-320-light", "Position")
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun portfolioNarrowAmoled() = render(ThemeMode.AMOLED, "portfolio-320-amoled", "Position")
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun marketNarrowDark() = render(ThemeMode.DARK, "market-320-dark", "Market")
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun marketNarrowLight() = render(ThemeMode.LIGHT, "market-320-light", "Market")
    // 1.7.1 Market: futures and options summary and the option chain in the desk layout.
    @Config(qualifiers = "w320dp-h2000dp-xxhdpi")
    @Test fun marketFnoNarrowDark() = render(ThemeMode.DARK, "market-fno-320-dark", "Market", tap = "Options", thenScrollTo = "Show option chain")
    @Config(qualifiers = "w393dp-h2000dp-xxhdpi")
    @Test fun marketFnoLight() = render(ThemeMode.LIGHT, "market-fno-light", "Market", tap = "Options", thenScrollTo = "Show option chain")
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun marketPivotsNarrowDark() = render(ThemeMode.DARK, "market-pivots-320-dark", "Market", scrollTo = "Support and resistance", tap = "Support and resistance", thenScrollTo = "Floor pivots")
    /** 1.7.4: peers and financials as desk tables at the narrowest width. */
    @Config(qualifiers = "w320dp-h2400dp-xxhdpi")
    @Test fun marketTablesNarrowDark() = render(ThemeMode.DARK, "market-tables-320-dark", "Market", extra = { c -> seedPeers(c); seedFinancials(); openCards() },
        tap = "Company", thenScrollTo = "Defence peers")

    /** Opens the folded Market cards the way a tap would, through the same saved setting. */
    private fun openCards() {
        val prefs = ApplicationProvider.getApplicationContext<Application>().getSharedPreferences("vimana_ui", android.content.Context.MODE_PRIVATE)
        prefs.edit().apply { listOf("Defence peers", "Financials").forEach { putBoolean("market.open.$it", true) } }.commit()
    }

    /** 1.7.4: an open future with a plan (stop, T1, T2), its card opened to show the level bar. */
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi")
    @Test fun positionLevelsNarrowDark() = render(ThemeMode.DARK, "position-levels-320-dark", "Position", extra = ::seedPlan,
        scrollTo = "Holdings", tap = "lots bought at")

    private suspend fun seedPlan(c: AppContainer) {
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.now(zone)
        val fut = `in`.smkt.vimana.core.market.Instrument("HAL", `in`.smkt.vimana.core.market.InstrumentType.FUTURE, today.plusDays(20), lotSize = 150)
        val plan = `in`.smkt.vimana.core.strategy.TradePlan(0, `in`.smkt.vimana.core.strategy.StrategyVersion.ORIGINAL_V1, "Sample breakout",
            `in`.smkt.vimana.core.strategy.Direction.LONG, `in`.smkt.vimana.core.money.Paise.of("4810"), `in`.smkt.vimana.core.money.Paise.of("4745"),
            `in`.smkt.vimana.core.money.Paise.of("4890"), `in`.smkt.vimana.core.money.Paise.of("4975"), java.time.Instant.now())
        c.plans.create(plan, fut, today.minusDays(1), 150, `in`.smkt.vimana.core.money.Paise.ZERO, "sample")
    }

    /** Sample quarterly and annual results (clearly sample values) for the financials table. */
    private suspend fun seedFinancials() {
        val now = System.currentTimeMillis()
        val q = listOf("2025-12" to 7_699.0, "2026-03" to 13_700.0, "2026-06" to 4_819.0, "2026-09" to 6_629.0)
        val rows = q.flatMap { (p, rev) ->
            listOf(
                `in`.smkt.vimana.data.db.FundamentalEntity("Revenue (₹ cr, quarterly)", p, rev, "", "Sample", now),
                `in`.smkt.vimana.data.db.FundamentalEntity("Operating profit (₹ cr, quarterly)", p, rev * 0.27, "", "Sample", now),
                `in`.smkt.vimana.data.db.FundamentalEntity("Net profit (₹ cr, quarterly)", p, rev * 0.2, "", "Sample", now),
            )
        } + listOf("2025-03" to 125.0, "2026-03" to 129.4).map { (p, eps) ->
            `in`.smkt.vimana.data.db.FundamentalEntity("EPS basic (₹, annual)", p, eps, "", "Sample", now)
        }
        db.derivatives().upsertFundamentals(rows)
    }

    /** 1.7.3: Today with a loss cap, a target month and a losing trade this month, so every row of the recovery card shows. */
    @Config(qualifiers = "w320dp-h1600dp-xxhdpi")
    @Test fun todayDeskNarrowDark() = render(ThemeMode.DARK, "today-desk-320-dark", extra = ::seedPace)
    @Config(qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test fun todayDeskLight() = render(ThemeMode.LIGHT, "today-desk-light", extra = ::seedPace)

    /** One sample long future idea issued at 08:45 today, so Today and Ideas show an idea with its levels. */
    private suspend fun seedIdea(c: AppContainer) {
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.now(zone)
        db.signals().insert(`in`.smkt.vimana.data.db.SignalEntity(
            ruleVersion = `in`.smkt.vimana.core.signals.RuleVersion.V3_1.id, source = "PRE_MARKET", validity = "INTRADAY", underlying = "HAL",
            instrumentType = "FUTURE", expiryEpochDay = today.plusDays(20).toEpochDay(), strikePaise = null, lotSize = 150, side = "LONG",
            entryLowPaise = 4_838_00, entryHighPaise = 4_852_00, stopPaise = 4_791_50, target1Paise = 4_912_00, target2Paise = 4_968_00,
            issuedAtMillis = today.atTime(8, 45).atZone(zone).toInstant().toEpochMilli(), tradeEpochDay = today.toEpochDay(),
            regime = "Trending", reason = "Sample idea for the screenshot: spot above its 20-day average and the future above its pivot.",
            levelSide = null,
        ))
    }

    private suspend fun seedPace(c: AppContainer) {
        seedIdea(c)
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.now(zone)
        c.settings.setMonthlyLossCap(20_000_00L)
        c.settings.setRecoveryTarget(today.plusMonths(11).withDayOfMonth(1).toEpochDay())
        val expiry = today.plusDays(20)
        c.portfolio.import("""
            date,type,expiry,strike,side,quantity,price,lot_size,charges
            $today,FUT,$expiry,,BUY,150,4750,150,60
            $today,FUT,$expiry,,SELL,150,4708.40,150,60
        """.trimIndent())
    }

    @Config(qualifiers = "w320dp-h2400dp-xxhdpi")
    @Test fun ideasIdeaNarrowDark() = render(ThemeMode.DARK, "ideas-idea-320-dark", "Ideas", tap = "Track record", extra = ::seedIdea, thenScrollTo = "Pre vs live vs post")

    @Config(qualifiers = "w320dp-h2400dp-xxhdpi")
    @Test fun ideasNarrowDark() = render(ThemeMode.DARK, "ideas-320-dark", "Ideas")
    @Config(qualifiers = "w320dp-h2400dp-xxhdpi")
    @Test fun ideasNarrowLight() = render(ThemeMode.LIGHT, "ideas-320-light", "Ideas")
    @Test fun askLight() = render(ThemeMode.LIGHT, "ask-light", "Ask")
    /** 1.7.2: legs ranked by return and the 30-day mark-to-market card, narrow and light. */
    @Config(qualifiers = "w320dp-h2000dp-xxhdpi")
    @Test fun portfolioLegsNarrowDark() = render(ThemeMode.DARK, "portfolio-legs-320-dark", "Position", scrollTo = "Position details", tap = "Position details",
        thenScrollTo = "How your legs are doing", extra = ::seedMoreLegs)

    /** Two more sample option legs priced from the sample chain: a bought call now below cost and a sold put now above it. */
    private suspend fun seedMoreLegs(c: AppContainer) {
        val zone = ZoneId.of("Asia/Kolkata")
        val expiry = LocalDate.now(zone).plusDays(20)
        val strikes = db.derivatives().latestStrikes("HAL", expiry.toEpochDay()).sorted()
        val call = strikes[strikes.size / 2 + 1] / 100
        val put = strikes[strikes.size / 2 - 1] / 100
        c.portfolio.import("""
            date,type,expiry,strike,side,quantity,price,lot_size
            ${LocalDate.now(zone).minusDays(3)},CE,$expiry,$call,BUY,150,96.40,150
            ${LocalDate.now(zone).minusDays(2)},PE,$expiry,$put,SELL,150,58.10,150
        """.trimIndent())
        val now = System.currentTimeMillis()
        db.market().upsertQuotes(listOf(
            QuoteEntity("HAL:CALL:$expiry:${call * 100}", 61_25, 70_10, null, null, null, "Sample", now),
            QuoteEntity("HAL:PUT:$expiry:${put * 100}", 34_80, 39_95, null, null, null, "Sample", now),
        ))
    }
    @Config(qualifiers = "w320dp-h1500dp-xxhdpi")
    @Test fun portfolioMtmNarrowDark() = render(ThemeMode.DARK, "portfolio-mtm-320-dark", "Position", scrollTo = "Position details", tap = "Position details", thenScrollTo = "30-day mark-to-market", extra = ::seedMtm)
    @Config(qualifiers = "w393dp-h1500dp-xxhdpi")
    @Test fun portfolioMtmLight() = render(ThemeMode.LIGHT, "portfolio-mtm-light", "Position", scrollTo = "Position details", tap = "Position details", thenScrollTo = "30-day mark-to-market", extra = ::seedMtm)

    /** Sample daily snapshots (clearly sample values) so the 30-day card has a line to draw. */
    private suspend fun seedMtm(c: AppContainer) {
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.now(zone)
        var net = -1_520_000_00L
        val rows = (29 downTo 0).map { today.minusDays(it.toLong()) }.filter { it.dayOfWeek.value <= 5 }.mapIndexed { k, d ->
            val day = ((3_400 * sin(k / 2.3) + (if (k % 4 == 0) -2_100 else 900)) * 100).toLong()
            net += day
            `in`.smkt.vimana.data.db.DailyMtmEntity(d.toEpochDay(), day, net, d.atTime(15, 30).atZone(zone).toInstant().toEpochMilli())
        }
        rows.forEach { db.dailyMtm().upsert(it) }
    }

    @Config(qualifiers = "w840dp-h1200dp-xxhdpi")
    @Test fun tabletDark() = render(ThemeMode.DARK, "tablet-dark", "Position")

    /** Sample peer quotes, clearly not market data, so the peers row has a long value. */
    private suspend fun seedPeers(c: AppContainer) {
        val now = System.currentTimeMillis()
        db.market().upsertQuotes(MarketKeys.PEERS.mapIndexed { i, p ->
            QuoteEntity(MarketKeys.peerKey(p), 30_000L + i * 1_000, 30_000L + i * 1_000 - (if (i % 2 == 0) 90 else -120), null, null, null, "Sample", now)
        })
    }

    /** Two made-up financial years of round trips, imported after one of them was also typed in by hand. */
    private val history = "date,type,expiry,strike,side,quantity,price,charges,lot_size,notes,ref\n" + listOf(
        listOf("2024-09-24", "FUT", "2024-10-31", "", "4430", "2024-09-27", "4470"), listOf("2024-10-15", "FUT", "2024-10-31", "", "4590", "2024-10-21", "4540"),
        listOf("2024-10-21", "PE", "2024-10-31", "4500", "71", "2024-10-31", "0.05"), listOf("2025-05-12", "FUT", "2025-05-29", "", "4700", "2025-05-23", "4960"),
        listOf("2025-08-01", "PE", "2025-08-28", "4300", "75.75", "2025-08-28", "2.20"), listOf("2026-05-04", "FUT", "2026-05-26", "", "4400", "2026-05-20", "4470"),
    ).flatMapIndexed { i, r ->
        listOf(listOf(r[0], r[1], r[2], r[3], "BUY", "150", r[4], "95", "150", "Sample", "s$i-B"), listOf(r[5], r[1], r[2], r[3], "SELL", "150", r[6], "210", "150", "Sample", "s$i-S"))
    }.joinToString("\n") { it.joinToString(",") }

    private suspend fun seedHistory(c: AppContainer) { c.portfolio.import(history) }

    private fun renderImport(theme: ThemeMode, name: String) {
        org.junit.Assume.assumeTrue(enabled())
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).build()
        val c = AppContainer(app) { db }
        val preview = runBlocking {
            c.portfolio.setCarriedForwardLoss(LocalDate.of(2026, 6, 1), Paise.of("185000"), "sample")
            val typed = history.lines().let { listOf(it[0]) + it.filter { l -> l.contains("s5-") }.map { l -> l.substringBeforeLast(",") + "," } }
            c.portfolio.import(typed.joinToString("\n"))
            c.portfolio.imports.preview(history)
        }
        rule.setContent {
            VimanaTheme(theme) {
                androidx.compose.material3.Surface { `in`.smkt.vimana.ui.portfolio.ImportPreviewPage(preview, false, { _, _ -> }, {}, {}) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Yes, it includes them").performClick()
        rule.mainClock.advanceTimeBy(1000)
        val out = File("build/screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Config(qualifiers = "w393dp-h1300dp-xxhdpi")
    @Test fun importPreviewDark() = renderImport(ThemeMode.DARK, "import-preview-dark")
    @Config(qualifiers = "w320dp-h1500dp-xxhdpi")
    @Test fun importPreviewNarrowLight() = renderImport(ThemeMode.LIGHT, "import-preview-320-light")
    @Config(qualifiers = "w393dp-h1300dp-xxhdpi")
    @Test fun journalYearsDark() = render(ThemeMode.DARK, "journal-years-dark", "Journal", scrollTo = "Year by year", tap = "Year by year", extra = ::seedHistory,
        thenScrollTo = "A year runs")
    @Config(qualifiers = "w320dp-h1500dp-xxhdpi")
    @Test fun everyTradeNarrowDark() = render(ThemeMode.DARK, "every-trade-320-dark", "Journal", scrollTo = "Every trade", tap = "Every trade", extra = ::seedHistory,
        thenScrollTo = "Trade history", thenTap = "Show")
}
