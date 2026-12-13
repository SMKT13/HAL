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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Manual dependency container. The app is small enough that a DI framework would add
 * build complexity without practical benefit.
 */
class AppContainer(
    private val app: Application,
    openDatabase: () -> VimanaDatabase = { VimanaDatabase.open(app, DatabaseKeyManager(app).passphrase()) },
) {
    val database: VimanaDatabase by lazy(openDatabase)
    val settings = SettingsRepository(app)
    val secrets = SecretStore(app)
    val portfolio by lazy { PortfolioRepository(database, settings) }
    val plans by lazy { TradePlanRepository(database, settings.settings.map { it.costMethod }.distinctUntilChanged()) }
    val planning by lazy { `in`.smkt.vimana.data.PlanningRepository(database, portfolio.state, plans.state, settings.settings) }
    /** A question handed from the Plan tab to Ask; Ask shows it in the input box, never sends it. */
    val askPrefill = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val backup by lazy { `in`.smkt.vimana.data.backup.BackupRepository(database, settings) }
    private val upstox = UpstoxClient(token = { secrets.get(SecretStore.UPSTOX_TOKEN) })
    val market by lazy { MarketDataRepository(database, upstox) { settings.setHolidays(it) } }
    val charges by lazy { `in`.smkt.vimana.data.ChargesRepository(database) }
    val signals by lazy {
        `in`.smkt.vimana.data.SignalRepository(database, { settings.settings.first().signalCostPaise }, nseCosts = {
            `in`.smkt.vimana.core.signals.CostModel.nse(charges.schedule(), settings.settings.first().slippageTicks,
                `in`.smkt.vimana.core.signals.RuleVersion.V3_1.tick)
        }, holidays = settings.settings.map { it.holidays })
    }
    private val refreshLock = Mutex()
    @Volatile private var lastLiveAlertCheck = 0L
    val alerts by lazy {
        `in`.smkt.vimana.data.AlertRepository(app, database, plans) { settings.settings.first().phoneAlerts }
    }
    val live by lazy {
        `in`.smkt.vimana.data.upstox.LiveFeed(database, upstox, market,
            inMarketHours = { RefreshWorker.isMarketWindow(java.time.ZonedDateTime.now(`in`.smkt.vimana.data.IST)) },
            onTicks = {
                // Plan alerts from live prices, at most every 15 seconds.
                val now = System.currentTimeMillis()
                if (now - lastLiveAlertCheck >= 15_000) { lastLiveAlertCheck = now; runCatching { alerts.check() } }
            })
    }

    /** Called when the app comes to the foreground / goes to the background. */
    fun onForeground(visible: Boolean) {
        if (visible && hasUpstoxToken()) live.start() else live.stop()
    }
    private val gemini = `in`.smkt.vimana.data.ask.GeminiClient(key = { secrets.get(SecretStore.GEMINI_KEY) })
    val ask by lazy { `in`.smkt.vimana.data.ask.AskRepository(database, gemini) { secrets.get(SecretStore.GEMINI_KEY) != null } }
    val aiBriefings by lazy { `in`.smkt.vimana.data.ask.AiBriefingRepository(database, gemini, { secrets.get(SecretStore.GEMINI_KEY) != null }) }

    /** Verifies a Gemini key with a tiny request before saving it. Returns null on success or an error message. */
    suspend fun connectGemini(key: String, model: String): String? {
        val k = key.trim(); val m = model.trim().ifEmpty { `in`.smkt.vimana.data.settings.DEFAULT_GEMINI_MODEL }
        if (k.length < 20) return "That does not look like a Gemini API key."
        `in`.smkt.vimana.data.ask.GeminiClient(key = { k }).validate(m)?.let { return it }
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

    private val nse by lazy { `in`.smkt.vimana.data.nse.NseFallback(database, `in`.smkt.vimana.data.nse.NseMcpClient()) }

    /**
     * Upstox first. NSE's official MCP is used only for what Upstox could not provide
     * (no token, or the quotes / daily-history part failed).
     */
    suspend fun refreshNow(includeSlow: Boolean = true): RefreshResult = refreshLock.withLock {
        val up = if (hasUpstoxToken()) market.refresh(includeSlow)
            else RefreshResult(java.time.Instant.now(), emptyList(), setOf(RefreshResult.ALL))
        val needQuotes = up.failed(RefreshResult.QUOTES)
        val needDaily = includeSlow && up.failed(RefreshResult.DAILY)
        val nseErrors = if (needQuotes || needDaily) nse.refresh(needQuotes, needDaily) else emptyList()
        val errors = up.errors + nseErrors +
            if ((needQuotes || needDaily) && nseErrors.isEmpty()) listOf("Used NSE (delayed) as backup") else emptyList()
        val r = up.copy(errors = errors)
        settings.recordRefresh(r.at.toEpochMilli(), errors.joinToString("; ").ifEmpty { null })
        runCatching { alerts.check() }
        runCatching { signals.update() }
        if (`in`.smkt.vimana.core.market.MarketCalendar.isTradingDay(java.time.LocalDate.now(`in`.smkt.vimana.data.IST), settings.settings.first().holidays)) {
            runCatching { portfolio.recordDailyMtm() }
        }
        r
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
