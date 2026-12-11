package `in`.smkt.halatlas

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.halatlas.ui.AtlasApp
import `in`.smkt.halatlas.ui.SettingsViewModel
import `in`.smkt.halatlas.ui.atlasViewModelFactory
import `in`.smkt.halatlas.ui.theme.AtlasTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val factory = atlasViewModelFactory((application as HalAtlasApp).container)
        setContent {
            val settingsVm: SettingsViewModel = viewModel(factory = factory)
            val settings by settingsVm.settings.collectAsStateWithLifecycle()
            AtlasTheme(settings.theme) { AtlasApp(factory) }
        }
    }
}
