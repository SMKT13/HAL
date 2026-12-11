package `in`.smkt.halatlas.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.smkt.halatlas.core.accounting.CostMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { DARK, AMOLED }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.DARK,
    val costMethod: CostMethod = CostMethod.FIFO,
    /** Explicit consent to send private portfolio context to an external AI provider. Off by default. */
    val aiPortfolioConsent: Boolean = false,
    /** Whether Gemini may be used at all (market-only questions). Off by default. */
    val externalAiEnabled: Boolean = false,
    val keepChatHistory: Boolean = true,
)

private val Context.dataStore by preferencesDataStore("settings")

class SettingsRepository(private val context: Context) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val cost = stringPreferencesKey("cost_method")
        val consent = booleanPreferencesKey("ai_portfolio_consent")
        val externalAi = booleanPreferencesKey("external_ai_enabled")
        val history = booleanPreferencesKey("keep_chat_history")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            costMethod = p[K.cost]?.let { runCatching { CostMethod.valueOf(it) }.getOrNull() } ?: CostMethod.FIFO,
            aiPortfolioConsent = p[K.consent] ?: false,
            externalAiEnabled = p[K.externalAi] ?: false,
            keepChatHistory = p[K.history] ?: true,
        )
    }

    suspend fun setTheme(t: ThemeMode) = context.dataStore.edit { it[K.theme] = t.name }
    suspend fun setCostMethod(m: CostMethod) = context.dataStore.edit { it[K.cost] = m.name }
    suspend fun setAiPortfolioConsent(v: Boolean) = context.dataStore.edit { it[K.consent] = v }
    suspend fun setExternalAiEnabled(v: Boolean) = context.dataStore.edit {
        it[K.externalAi] = v
        if (!v) it[K.consent] = false
    }
    suspend fun setKeepChatHistory(v: Boolean) = context.dataStore.edit { it[K.history] = v }
}
