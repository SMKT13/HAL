package `in`.smkt.vimana

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.ui.VimanaUi
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import `in`.smkt.vimana.ui.theme.VimanaTheme
import `in`.smkt.vimana.data.settings.ThemeMode
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import `in`.smkt.vimana.ui.lock.DeviceAuth
import `in`.smkt.vimana.ui.lock.LocalDeviceAuth
import `in`.smkt.vimana.ui.lock.LockGate
import `in`.smkt.vimana.ui.lock.deviceHasScreenLock
import `in`.smkt.vimana.ui.lock.hideFromRecents
import `in`.smkt.vimana.ui.common.DatabaseProblemScreen

class MainActivity : ComponentActivity() {
    private val auth = DeviceAuth(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as VimanaApp).container
        container.databaseProblem()?.let { problem ->
            setContent {
                VimanaTheme(ThemeMode.DARK) {
                    DatabaseProblemScreen(problem.javaClass.simpleName + (problem.message?.let { ": ${it.take(REASON_CHARS)}" } ?: "")) {
                        container.setAsideUnreadableDatabase()
                        recreate()
                    }
                }
            }
            return
        }
        val factory = vimanaViewModelFactory(container)
        setContent {
            val settingsVm: SettingsViewModel = viewModel(factory = factory)
            val settings by settingsVm.settings.collectAsStateWithLifecycle()
            val light = settings.theme == ThemeMode.LIGHT
            LaunchedEffect(light) {
                // Status and navigation bar icons follow the app theme, not the system theme.
                val style = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    else SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            val lockOn by settingsVm.appLock.collectAsStateWithLifecycle()
            LaunchedEffect(lockOn) { lockOn?.let { hideFromRecents(this@MainActivity, it) } }
            VimanaTheme(settings.theme) {
                CompositionLocalProvider(LocalDeviceAuth provides auth) {
                    LockGate(lockOn, container.lock, { deviceHasScreenLock(this) }, auth.error,
                        onUnlock = { auth.confirm("Unlock Vimana") { container.lock.unlock() } }) { VimanaUi(factory) }
                }
            }
        }
    }

    // Live prices stream only while Vimana is on screen, to save battery and data.
    override fun onStart() {
        super.onStart()
        (application as VimanaApp).container.run { lock.onReturn(); onForeground(true) }
    }
    override fun onStop() {
        (application as VimanaApp).container.run { lock.onLeave(); onForeground(false) }
        // Leaving the app: show the latest live price on the home screen widget.
        `in`.smkt.vimana.widget.VimanaWidget.requestUpdate(applicationContext)
        super.onStop()
    }
}

private const val REASON_CHARS = 160
