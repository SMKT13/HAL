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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val factory = vimanaViewModelFactory((application as VimanaApp).container)
        setContent {
            val settingsVm: SettingsViewModel = viewModel(factory = factory)
            val settings by settingsVm.settings.collectAsStateWithLifecycle()
            val light = settings.theme == `in`.smkt.vimana.data.settings.ThemeMode.LIGHT
            androidx.compose.runtime.LaunchedEffect(light) {
                // Status and navigation bar icons follow the app theme, not the system theme.
                val style = if (light) androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    else androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            VimanaTheme(settings.theme) { VimanaUi(factory) }
        }
    }

    // Live prices stream only while Vimana is on screen, to save battery and data.
    override fun onStart() { super.onStart(); (application as VimanaApp).container.onForeground(true) }
    override fun onStop() { (application as VimanaApp).container.onForeground(false); super.onStop() }
}
