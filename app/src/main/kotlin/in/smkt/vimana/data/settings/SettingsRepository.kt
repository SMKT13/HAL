package `in`.smkt.vimana.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.ClosingLevels
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

enum class ThemeMode { LIGHT, DARK, AMOLED }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.DARK,
    val costMethod: CostMethod = CostMethod.FIFO,
    /** Explicit consent to send private portfolio context to an external AI provider. Off by default. */
    val aiPortfolioConsent: Boolean = false,
    /** Whether Gemini may be used at all (market-only questions). Off by default. */
    val externalAiEnabled: Boolean = false,
    val keepChatHistory: Boolean = true,
    val lastRefreshMillis: Long? = null,
    /** Errors from the last refresh, joined; null when it fully succeeded. */
    val lastRefreshError: String? = null,
    val upstoxConnected: Boolean = false,
    val geminiConnected: Boolean = false,
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    /** Phone notifications for trade-plan exit alerts. */
    val phoneAlerts: Boolean = true,
    /** Show your P&L and loss left on the home screen widget, where anyone can see it. Off by default. */
    val widgetShowsMine: Boolean = false,
    /** Optional monthly realised-loss cap in paise for the Plan tab; null = off (default). */
    val monthlyLossCapPaise: Long? = null,
    /** Optional date (epoch day) by which the owner wants the loss recovered. */
    val recoveryTargetEpochDay: Long? = null,
    /** Estimated charges per signal round trip, in paise, deducted when a signal result is locked. 0 = before charges. */
    val signalCostPaise: Long = 0,
    /** Slippage assumed per side when scoring ideas, in ticks (0.05 each). Default 1; 0 = none. */
    val slippageTicks: Int = DEFAULT_SLIPPAGE_TICKS,
    /** Trading capital in paise for position sizing on the Exit and re-entry card; null = not set. */
    val tradingCapitalPaise: Long? = null,
    /** Risk per trade for that sizing, in basis points of capital (100 = 1%). */
    val riskPerTradeBps: Int = DEFAULT_RISK_BPS,
    /**
     * Extra tools (1.13.0): the Ideas tab and its briefings, Today's idea card and Market's peers, financials and
     * shareholding cards. Off by default to keep the app on the trend rule and loss recovery. Only hides screens;
     * ideas are still issued and scored in the background, so the track record keeps building.
     */
    val showExtras: Boolean = false,
    /** Label HAL headlines with Gemini Decision and alert only for the important ones. Sends headline text only. Off by default. */
    val newsSorting: Boolean = false,
    /** Ask for a fingerprint or the phone's PIN to open the app. Off by default; belongs to this phone, so not in backups. */
    val appLock: Boolean = false,
    /** NSE F&O trading holidays from the broker; null until first fetched. */
    val holidays: Map<LocalDate, String>? = null,
    /** The owner's HAL closing prices to exit on (1.21.0); null = off. */
    val closingLevels: ClosingLevels? = null,
    /** The owner's trading rules in their own words, one per line; null = none written. */
    val myRules: String? = null,
)

const val DEFAULT_SLIPPAGE_TICKS = 1
const val DEFAULT_RISK_BPS = 100
const val MAX_RISK_BPS = 500
const val MAX_SLIPPAGE_TICKS = 20
const val MAX_RULES_CHARS = 2_000

const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"

private val Context.dataStore by preferencesDataStore("settings")

@Suppress("TooManyFunctions") // one setter per stored setting
class SettingsRepository(private val context: Context) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val cost = stringPreferencesKey("cost_method")
        val consent = booleanPreferencesKey("ai_portfolio_consent")
        val externalAi = booleanPreferencesKey("external_ai_enabled")
        val history = booleanPreferencesKey("keep_chat_history")
        val lastRefresh = androidx.datastore.preferences.core.longPreferencesKey("last_refresh")
        val lastError = stringPreferencesKey("last_refresh_error")
        val connected = booleanPreferencesKey("upstox_connected")
        val gemini = booleanPreferencesKey("gemini_connected")
        val geminiModel = stringPreferencesKey("gemini_model")
        val phoneAlerts = booleanPreferencesKey("phone_alerts")
        val widgetMine = booleanPreferencesKey("widget_shows_mine")
        val lossCap = androidx.datastore.preferences.core.longPreferencesKey("monthly_loss_cap_paise")
        val target = androidx.datastore.preferences.core.longPreferencesKey("recovery_target_epoch_day")
        val signalCost = androidx.datastore.preferences.core.longPreferencesKey("signal_cost_paise")
        val slippage = androidx.datastore.preferences.core.intPreferencesKey("slippage_ticks")
        val holidays = stringPreferencesKey("nse_holidays")
        val capital = androidx.datastore.preferences.core.longPreferencesKey("trading_capital_paise")
        val riskBps = androidx.datastore.preferences.core.intPreferencesKey("risk_per_trade_bps")
        val extras = booleanPreferencesKey("show_extras")
        val newsSorting = booleanPreferencesKey("news_sorting")
        val appLock = booleanPreferencesKey("app_lock")
        val closeExit = androidx.datastore.preferences.core.longPreferencesKey("close_exit_paise")
        val closeStep = androidx.datastore.preferences.core.longPreferencesKey("close_step_paise")
        val closeThen = androidx.datastore.preferences.core.longPreferencesKey("close_exit_after_step_paise")
        val closeSetOn = androidx.datastore.preferences.core.longPreferencesKey("close_set_on_epoch_day")
        val closeStepped = androidx.datastore.preferences.core.longPreferencesKey("close_stepped_on_epoch_day")
        val myRules = stringPreferencesKey("my_rules")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            costMethod = p[K.cost]?.let { runCatching { CostMethod.valueOf(it) }.getOrNull() } ?: CostMethod.FIFO,
            aiPortfolioConsent = p[K.consent] ?: false,
            externalAiEnabled = p[K.externalAi] ?: false,
            keepChatHistory = p[K.history] ?: true,
            lastRefreshMillis = p[K.lastRefresh],
            lastRefreshError = p[K.lastError]?.takeIf { it.isNotEmpty() },
            upstoxConnected = p[K.connected] ?: false,
            geminiConnected = p[K.gemini] ?: false,
            geminiModel = p[K.geminiModel]?.takeIf { it.isNotBlank() } ?: DEFAULT_GEMINI_MODEL,
            phoneAlerts = p[K.phoneAlerts] ?: true,
            widgetShowsMine = p[K.widgetMine] ?: false,
            monthlyLossCapPaise = p[K.lossCap]?.takeIf { it > 0 },
            recoveryTargetEpochDay = p[K.target],
            signalCostPaise = p[K.signalCost]?.coerceAtLeast(0) ?: 0,
            slippageTicks = p[K.slippage]?.coerceIn(0, MAX_SLIPPAGE_TICKS) ?: DEFAULT_SLIPPAGE_TICKS,
            holidays = p[K.holidays]?.let(::decodeHolidays),
            tradingCapitalPaise = p[K.capital]?.takeIf { it > 0 },
            riskPerTradeBps = p[K.riskBps]?.coerceIn(1, MAX_RISK_BPS) ?: DEFAULT_RISK_BPS,
            showExtras = p[K.extras] ?: false,
            newsSorting = p[K.newsSorting] ?: false,
            appLock = p[K.appLock] ?: false,
            closingLevels = p[K.closeExit]?.let { exit ->
                ClosingLevels(Paise(exit), p[K.closeStep]?.let(::Paise), p[K.closeThen]?.let(::Paise), LocalDate.ofEpochDay(p[K.closeSetOn] ?: 0),
                    p[K.closeStepped]?.let(LocalDate::ofEpochDay))
            },
            myRules = p[K.myRules],
        )
    }

    suspend fun setTheme(t: ThemeMode) = context.dataStore.edit { it[K.theme] = t.name }
    suspend fun setCostMethod(m: CostMethod) = context.dataStore.edit { it[K.cost] = m.name }
    suspend fun setAiPortfolioConsent(v: Boolean) = context.dataStore.edit { it[K.consent] = v }
    suspend fun setExternalAiEnabled(v: Boolean) = context.dataStore.edit {
        it[K.externalAi] = v
        if (!v) { it[K.consent] = false; it[K.newsSorting] = false }
    }
    suspend fun recordRefresh(atMillis: Long, error: String?) = context.dataStore.edit {
        it[K.lastRefresh] = atMillis
        it[K.lastError] = error ?: ""
    }
    /** Null or a non-positive amount turns the cap off. */
    suspend fun setMonthlyLossCap(paise: Long?) = context.dataStore.edit {
        if (paise == null || paise <= 0) it.remove(K.lossCap) else it[K.lossCap] = paise
    }
    suspend fun setSignalCost(paise: Long) = context.dataStore.edit {
        if (paise <= 0) it.remove(K.signalCost) else it[K.signalCost] = paise
    }
    suspend fun setHolidays(h: Map<LocalDate, String>) = context.dataStore.edit { it[K.holidays] = encodeHolidays(h) }
    suspend fun setSlippageTicks(ticks: Int) = context.dataStore.edit { it[K.slippage] = ticks.coerceIn(0, MAX_SLIPPAGE_TICKS) }
    suspend fun setRecoveryTarget(epochDay: Long?) = context.dataStore.edit {
        if (epochDay == null) it.remove(K.target) else it[K.target] = epochDay
    }
    /** Null or a non-positive amount clears the capital; risk is kept between 0.01% and 5%. */
    suspend fun setSizing(capitalPaise: Long?, riskBps: Int) = context.dataStore.edit {
        if (capitalPaise == null || capitalPaise <= 0) it.remove(K.capital) else it[K.capital] = capitalPaise
        it[K.riskBps] = riskBps.coerceIn(1, MAX_RISK_BPS)
    }
    suspend fun setPhoneAlerts(v: Boolean) = context.dataStore.edit { it[K.phoneAlerts] = v }
    suspend fun setWidgetShowsMine(v: Boolean) = context.dataStore.edit { it[K.widgetMine] = v }
    suspend fun setNewsSorting(v: Boolean) = context.dataStore.edit { it[K.newsSorting] = v }
    suspend fun setAppLock(v: Boolean) = context.dataStore.edit { it[K.appLock] = v }
    /** All of it or nothing; null, or levels without an exit, turns the rule off. */
    suspend fun setClosingLevels(l: ClosingLevels?) = context.dataStore.edit {
        listOf(K.closeExit, K.closeStep, K.closeThen, K.closeSetOn, K.closeStepped).forEach { k -> it.remove(k) }
        val exit = l?.exitBelow ?: return@edit
        it[K.closeExit] = exit.value
        l.stepUpAbove?.let { p -> it[K.closeStep] = p.value }
        l.exitAfterStepUp?.let { p -> it[K.closeThen] = p.value }
        it[K.closeSetOn] = l.setOn.toEpochDay()
        l.steppedUpOn?.let { d -> it[K.closeStepped] = d.toEpochDay() }
    }
    suspend fun setMyRules(text: String?) = context.dataStore.edit {
        val t = text?.trim().orEmpty().take(MAX_RULES_CHARS)
        if (t.isEmpty()) it.remove(K.myRules) else it[K.myRules] = t
    }
    suspend fun setShowExtras(v: Boolean) = context.dataStore.edit { it[K.extras] = v }

    suspend fun setGemini(connected: Boolean, model: String? = null) = context.dataStore.edit {
        it[K.gemini] = connected
        if (model != null) it[K.geminiModel] = model
        if (!connected) { it[K.externalAi] = false; it[K.consent] = false; it[K.newsSorting] = false }
    }

    suspend fun setUpstoxConnected(v: Boolean) = context.dataStore.edit {
        it[K.connected] = v
        if (!v) { it.remove(K.lastError); it.remove(K.lastRefresh) }
    }

    suspend fun setKeepChatHistory(v: Boolean) = context.dataStore.edit { it[K.history] = v }
}

/** One "date TAB name" line per holiday; names never contain tabs or newlines (they are replaced). */
internal fun encodeHolidays(h: Map<LocalDate, String>): String =
    h.toSortedMap().entries.joinToString(NL) { (d, n) -> d.toString() + TAB + n.replace(TAB, " ").replace(NL, " ") }

private const val TAB = "\t"
private const val NL = "\n"

internal fun decodeHolidays(s: String): Map<LocalDate, String> = s.lines().mapNotNull { line ->
    val parts = line.split('\t', limit = 2)
    runCatching { LocalDate.parse(parts[0]) }.getOrNull()?.let { it to parts.getOrElse(1) { "Holiday" } }
}.toMap()
