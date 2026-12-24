package `in`.smkt.vimana.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.data.attempt
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.data.settings.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import `in`.smkt.vimana.core.backup.BackupException
import `in`.smkt.vimana.data.backup.BackupPreview
import `in`.smkt.vimana.data.backup.BackupRepository
import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    /** The "Show extra tools" switch; null until it has been read, so nothing acts on the default by mistake. */
    val showExtras: StateFlow<Boolean?> = c.settings.settings.map { it.showExtras }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** The app lock switch; null until it has been read, so the app never opens on the default by mistake. */
    val appLock: StateFlow<Boolean?> = c.settings.settings.map { it.appLock }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun setAppLock(v: Boolean) = viewModelScope.launch { c.settings.setAppLock(v) }
    fun setTheme(t: ThemeMode) = viewModelScope.launch { c.settings.setTheme(t) }
    fun setCostMethod(m: CostMethod) = viewModelScope.launch { c.settings.setCostMethod(m) }
    fun setExternalAi(v: Boolean) = viewModelScope.launch { c.settings.setExternalAiEnabled(v) }
    fun setPortfolioConsent(v: Boolean) = viewModelScope.launch { c.settings.setAiPortfolioConsent(v) }
    fun setKeepHistory(v: Boolean) = viewModelScope.launch { c.settings.setKeepChatHistory(v) }
    fun setPhoneAlerts(v: Boolean) = viewModelScope.launch { c.settings.setPhoneAlerts(v) }
    /** Result of the first sort after switching on, so a key without access shows at once. */
    val newsMessage = MutableStateFlow<String?>(null)
    fun setNewsSorting(v: Boolean) = viewModelScope.launch {
        c.settings.setNewsSorting(v)
        if (!v) { newsMessage.value = null; return@launch }
        newsMessage.value = "Sorting stored headlines…"
        var done = 0
        val error = attempt("News sorting") { done = c.news.update() }
        newsMessage.value = error?.let { "$it. Headlines are shown and alerted as before; it tries again on the next refresh." }
            ?: if (done > 0) "$done headlines sorted. See Market, Company." else "On. New headlines are sorted when the app refreshes."
    }
    fun setShowExtras(v: Boolean) = viewModelScope.launch { c.settings.setShowExtras(v) }
    fun setWidgetShowsMine(v: Boolean) = viewModelScope.launch {
        c.settings.setWidgetShowsMine(v)
        `in`.smkt.vimana.widget.VimanaWidget.updateAll(c.app, c)
    }

    val busy = MutableStateFlow(false)
    val upstoxMessage = MutableStateFlow<String?>(null)

    fun connectUpstox(token: String) = viewModelScope.launch {
        busy.value = true
        upstoxMessage.value = "Checking token…"
        val err = c.connectUpstox(token)
        if (err != null) { upstoxMessage.value = err; busy.value = false; return@launch }
        upstoxMessage.value = "Connected. Downloading market data…"
        val r = c.refreshNow(includeSlow = true)
        upstoxMessage.value = if (r.errors.isEmpty()) "Connected. Market data updated." else "Connected, with ${r.errors.size} issue(s); see status below."
        busy.value = false
    }

    fun refresh() = viewModelScope.launch {
        if (busy.value) return@launch
        busy.value = true
        upstoxMessage.value = "Refreshing…"
        val r = c.refreshNow(includeSlow = true)
        upstoxMessage.value = if (r.errors.isEmpty()) "Market data updated." else "Updated with ${r.errors.size} issue(s)."
        busy.value = false
    }

    val geminiMessage = MutableStateFlow<String?>(null)
    fun connectGemini(key: String, model: String) = viewModelScope.launch {
        busy.value = true
        geminiMessage.value = "Checking key…"
        geminiMessage.value = c.connectGemini(key, model) ?: "Gemini connected. Turn on \"Use Gemini for answers\" below to use it."
        busy.value = false
    }
    fun setGeminiModel(model: String) = viewModelScope.launch {
        busy.value = true
        geminiMessage.value = "Checking model…"
        geminiMessage.value = c.setGeminiModel(model) ?: "Model changed to ${model.trim()}."
        busy.value = false
    }
    fun disconnectGemini() = viewModelScope.launch {
        c.disconnectGemini()
        geminiMessage.value = "Gemini key removed from this device."
    }

    // ---- Backup and restore ----
    val backupMessage = MutableStateFlow<String?>(null)
    val restorePreview = MutableStateFlow<Pair<BackupPreview, JsonObject>?>(null)
    private var exportPassword: CharArray? = null

    fun prepareExport(password: String) { exportPassword = password.toCharArray() }

    fun writeBackup(uri: Uri?, resolver: ContentResolver, appVersion: String) = viewModelScope.launch {
        val pw = exportPassword; exportPassword = null
        if (uri == null || pw == null) {
            pw?.fill(' ')
            // A file was picked but the password is gone: Android closed the app meanwhile. The file is left alone, since
            // it can be an older backup the owner chose to replace.
            if (uri != null) backupMessage.value = "Backup not saved: Vimana was closed while you chose the file, so your password " +
                "was lost. Create the backup again. If a new file was made, it is empty and you can delete it."
            return@launch
        }
        busy.value = true
        backupMessage.value = "Creating backup…"
        backupMessage.value = try {
            val bytes = c.backup.export(pw, appVersion)
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            }
            "Backup saved (${bytes.size / 1024} KB). Keep the password safe: it cannot be recovered."
        } catch (e: BackupException) {
            e.message
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            "Could not save the backup: ${e.javaClass.simpleName}"
        } finally { pw.fill(' '); busy.value = false }
    }

    fun readBackup(uri: Uri, password: String, resolver: ContentResolver) = viewModelScope.launch {
        busy.value = true
        backupMessage.value = "Reading backup…"
        val pw = password.toCharArray()
        try {
            val bytes = kotlinx.coroutines.withContext(Dispatchers.IO) {
                (resolver.openInputStream(uri) ?: throw BackupException("Could not open the file")).use { BackupRepository.readLimited(it) }
            }
            restorePreview.value = c.backup.read(bytes, pw)
            backupMessage.value = null
        } catch (e: BackupException) { backupMessage.value = e.message } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            backupMessage.value = "Could not read the file: ${e.javaClass.simpleName}"
        } finally { pw.fill(' '); busy.value = false }
    }

    fun confirmRestore() = viewModelScope.launch {
        val p = restorePreview.value ?: return@launch
        restorePreview.value = null
        busy.value = true
        try {
            backupMessage.value = try {
                c.backup.restore(p.second)
                "Backup restored."
            } catch (e: BackupException) {
                e.message // a partial restore says exactly what was and was not restored
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                "Restore failed and nothing was changed: ${e.javaClass.simpleName}"
            }
        } finally { busy.value = false }
    }
    fun cancelRestore() { restorePreview.value = null }

    fun disconnectUpstox() = viewModelScope.launch {
        c.disconnectUpstox()
        upstoxMessage.value = "Token removed from this device."
    }
}
