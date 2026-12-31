package `in`.smkt.vimana

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.app.Application
import `in`.smkt.vimana.core.upstox.UpstoxException
import `in`.smkt.vimana.core.upstox.UpstoxParser
import `in`.smkt.vimana.data.PortfolioRepository
import `in`.smkt.vimana.data.TradePlanRepository
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.security.DatabaseKeyManager
import `in`.smkt.vimana.data.security.SecretStore
import `in`.smkt.vimana.data.settings.SettingsRepository
import `in`.smkt.vimana.data.upstox.MarketDataRepository
import `in`.smkt.vimana.data.upstox.RefreshResult
import `in`.smkt.vimana.data.upstox.RefreshWorker
import `in`.smkt.vimana.data.upstox.UpstoxClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.ui.portfolio.TrendView
import `in`.smkt.vimana.ui.portfolio.trendOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.data.attempt
import `in`.smkt.vimana.data.closingStatus
import java.time.LocalDate
import `in`.smkt.vimana.core.signals.CostModel
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.data.AlertRepository
import `in`.smkt.vimana.data.ChargesRepository
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PlanningRepository
import `in`.smkt.vimana.data.SignalRepository
import `in`.smkt.vimana.data.ask.AiBriefingRepository
import `in`.smkt.vimana.data.ask.AskRepository
import `in`.smkt.vimana.data.ask.GeminiClient
import `in`.smkt.vimana.data.ask.NewsSorter
import `in`.smkt.vimana.data.backup.BackupRepository
import `in`.smkt.vimana.data.nse.NseFallback
import `in`.smkt.vimana.data.nse.NseMcpClient
import `in`.smkt.vimana.data.settings.DEFAULT_GEMINI_MODEL
import `in`.smkt.vimana.data.upstox.LiveFeed
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Manual dependency container. The app is small enough that a DI framework would add
 * build complexity without practical benefit.
 */
@Suppress("TooManyFunctions") // one entry point per connection, plus start-up and refresh
class AppContainer(
    val app: Application,
    openDatabase: () -> VimanaDatabase = { VimanaDatabase.open(app, DatabaseKeyManager(app).passphrase()) },
) {
    val database: VimanaDatabase by lazy(openDatabase)

    /**
     * Opens the database once and returns why it can't be opened, or null when it is fine. A failed open is not
     * cached, so a later call tries again (review finding 6: a lost Keystore key used to crash every launch).
     */
    @Suppress("TooGenericExceptionCaught") // any open failure is shown on the recovery screen instead of crashing
    fun databaseProblem(): Throwable? = try {
        database.openHelper.writableDatabase
        null
    } catch (e: Exception) {
        e
    }

    /**
     * Moves an unreadable database and its key aside (renamed, never deleted), so the app can start with an empty
     * database and the owner can restore a backup. Returns the suffix the files were renamed with.
     */
    fun setAsideUnreadableDatabase(nowMillis: Long = System.currentTimeMillis()): String =
        DatabaseKeyManager.setAside(app, VimanaDatabase.NAME, nowMillis)
    val settings = SettingsRepository(app)
    val lock = `in`.smkt.vimana.ui.lock.AppLock()
    val secrets = SecretStore(app)
    val portfolio by lazy { PortfolioRepository(database, settings) }
    val plans by lazy { TradePlanRepository(database, settings.settings.map { it.costMethod }.distinctUntilChanged()) }
    val planning by lazy { PlanningRepository(database, portfolio.state, plans.state, settings.settings) }
    /** A question handed from the Plan tab to Ask; Ask shows it in the input box, never sends it. */
    val askPrefill = MutableStateFlow<String?>(null)
    val backup by lazy { BackupRepository(database, settings) }
    private val upstox = UpstoxClient(token = { secrets.get(SecretStore.UPSTOX_TOKEN) })
    val market by lazy {
        MarketDataRepository(database, upstox, needsHolidays = {
            !MarketCalendar.holidaysKnown(LocalDate.now(IST), settings.settings.first().holidays)
        }) { settings.setHolidays(it) }
    }
    val charges by lazy { ChargesRepository(database) }
    val signals by lazy {
        SignalRepository(database, { settings.settings.first().signalCostPaise }, nseCosts = {
            CostModel.nse(charges.schedule(), settings.settings.first().slippageTicks,
                RuleVersion.V3_1.tick)
        }, holidays = settings.settings.map { it.holidays }, newsLabels = news.labels)
    }
    private val refreshLock = Mutex()
    @Volatile private var lastLiveAlertCheck = 0L
    val alerts by lazy {
        AlertRepository(app, database, plans, trend = {
            // Same bars as the card (split-adjusted, no one-year minimum): the rule needs 51 daily closes.
            val bars = `in`.smkt.vimana.core.analysis.splitAdjustedBars(
                database.market().observeCandles(`in`.smkt.vimana.core.market.MarketKeys.SPOT, "1d").first().map { it.toCore() }, IST)
            trendOf(bars, TrendView.exposure(portfolio.state.first()).first, LocalDate.now(IST), settings.settings.first().holidays)
        }, newsLabels = { news.labels.first() }, closing = {
            closingStatus(database, settings.settings.first().closingLevels, LocalDate.now(IST))
        }) { settings.settings.first().phoneAlerts }
    }
    val live by lazy {
        LiveFeed(database, upstox, market,
            inMarketHours = { RefreshWorker.isMarketWindow(ZonedDateTime.now(IST), settings.settings.first().holidays) },
            onTicks = {
                // Plan alerts from live prices, at most every 15 seconds.
                val now = System.currentTimeMillis()
                if (now - lastLiveAlertCheck >= LIVE_ALERT_GAP_MS) {
                    lastLiveAlertCheck = now
                    // A failure here is retried on the next tick and reported by the next refresh.
                    attempt("Alerts") { alerts.check() }
                }
            })
    }

    /** Called when the app comes to the foreground / goes to the background. */
    fun onForeground(visible: Boolean) {
        if (visible && hasUpstoxToken() && databaseProblem() == null) live.start() else live.stop()
    }
    private val gemini = GeminiClient(key = { secrets.get(SecretStore.GEMINI_KEY) })
    val ask by lazy { AskRepository(database, gemini) { secrets.get(SecretStore.GEMINI_KEY) != null } }
    val news by lazy {
        NewsSorter(app, database, gemini, settings.settings.map {
            it.newsSorting && it.externalAiEnabled && secrets.get(SecretStore.GEMINI_KEY) != null
        }.distinctUntilChanged())
    }
    val aiBriefings by lazy { AiBriefingRepository(database, gemini, { secrets.get(SecretStore.GEMINI_KEY) != null }) }

    /** Verifies a Gemini key with a tiny request before saving it. Returns null on success or an error message. */
    suspend fun connectGemini(key: String, model: String): String? {
        val k = key.trim(); val m = model.trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        if (k.length < 20) return "That does not look like a Gemini API key."
        GeminiClient(key = { k }).validate(m)?.let { return it }
        secrets.put(SecretStore.GEMINI_KEY, k)
        settings.setGemini(true, m)
        return null
    }

    /** Changes the model for a saved key after checking it exists. */
    suspend fun setGeminiModel(model: String): String? {
        val m = model.trim().ifEmpty { return "Enter a model name" }
        gemini.validate(m)?.let { return it }
        settings.setGemini(true, m)
        return null
    }

    suspend fun disconnectGemini() {
        secrets.delete(SecretStore.GEMINI_KEY)
        settings.setGemini(false)
    }

    fun hasUpstoxToken() = secrets.get(SecretStore.UPSTOX_TOKEN) != null

    private val nse by lazy { NseFallback(database, NseMcpClient()) }

    /** True when HAL's stored daily prices miss a finished session, or there are none. */
    private suspend fun halDailyIsStale(): Boolean {
        val last = database.market().observeCandles(`in`.smkt.vimana.core.market.MarketKeys.SPOT, "1d").first().maxOfOrNull { it.timeMillis } ?: return true
        return MarketCalendar.dailyIsStale(Instant.ofEpochMilli(last).atZone(IST).toLocalDate(), LocalDate.now(IST), settings.settings.first().holidays)
    }

    /**
     * Upstox first. NSE's official MCP is used only for what Upstox could not provide
     * (no token, or the quotes / daily-history part failed). Runs off the caller's thread: a screen can start it.
     */
    suspend fun refreshNow(includeSlow: Boolean = true): RefreshResult = withContext(Dispatchers.Default) {
        refreshLock.withLock { refreshLocked(includeSlow) }
    }

    private suspend fun refreshLocked(includeSlow: Boolean): RefreshResult {
        val up = if (hasUpstoxToken()) market.refresh(includeSlow)
            else RefreshResult(Instant.now(), emptyList(), setOf(RefreshResult.ALL))
        val needQuotes = up.failed(RefreshResult.QUOTES)
        val needDaily = up.needsDailyBackup(includeSlow, halDailyIsStale())
        val pages = if (includeSlow) NseFallback.FULL_HISTORY else NseFallback.RECENT
        val nseErrors = if (needQuotes || needDaily) nse.refresh(needQuotes, needDaily, pages) else emptyList()
        val errors = up.errors + nseErrors +
            if ((needQuotes || needDaily) && nseErrors.isEmpty()) listOf("Used NSE (delayed) as backup") else emptyList()
        val followUp = listOfNotNull(
            attempt("News sorting") { news.update() }, // before alerts, which skip routine headlines
            attempt("Alerts") { alerts.check() },
            attempt("Signals") { signals.update() },
            if (MarketCalendar.isTradingDay(LocalDate.now(IST), settings.settings.first().holidays)) {
                attempt("Daily P&L") { portfolio.recordDailyMtm() }
            } else null,
        )
        val all = errors + followUp
        settings.recordRefresh(up.at.toEpochMilli(), all.joinToString("; ").ifEmpty { null })
        // Display only: the widget handles its own failures, so this never fails the refresh; cancellation still stops it.
        `in`.smkt.vimana.widget.VimanaWidget.updateAll(app, this)
        return up.copy(errors = all)
    }

    /** Verifies a token with a harmless read before saving it. Returns null on success or an error message. */
    suspend fun connectUpstox(token: String): String? {
        val clean = token.trim()
        if (clean.length < 20) return "That does not look like an Upstox token."
        val probe = UpstoxClient(token = { clean })
        return try {
            UpstoxParser.search(probe.get("/v2/instruments/search", mapOf("query" to "HAL", "exchanges" to "NSE", "segments" to "EQ", "records" to "1")))
            secrets.put(SecretStore.UPSTOX_TOKEN, clean)
            settings.setUpstoxConnected(true)
            RefreshWorker.schedule(app)
            live.start()
            null
        } catch (e: UpstoxException) { e.message ?: "Upstox rejected the token" }
    }

    suspend fun disconnectUpstox() {
        live.stop()
        secrets.delete(SecretStore.UPSTOX_TOKEN)
        settings.setUpstoxConnected(false)
    }
}

class VimanaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Runs with Upstox when a token is saved, otherwise with the NSE backup source.
        runCatching { RefreshWorker.schedule(this) } // WorkManager is absent only in unit tests
    }
}

private const val LIVE_ALERT_GAP_MS = 15_000L
