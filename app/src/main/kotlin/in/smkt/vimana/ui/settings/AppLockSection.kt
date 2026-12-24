package `in`.smkt.vimana.ui.settings

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import `in`.smkt.vimana.VimanaApp
import `in`.smkt.vimana.ui.common.ErrorText
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.lock.LocalDeviceAuth
import `in`.smkt.vimana.ui.lock.deviceHasScreenLock

/** The app lock switch. Changing it either way needs the owner's fingerprint or PIN, which also proves it works here. */
@Composable
internal fun AppLockSection(on: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val auth = LocalDeviceAuth.current
    var secure by remember { mutableStateOf(deviceHasScreenLock(context)) }
    LifecycleResumeEffect(Unit) { // the owner may have just set a PIN in the phone's settings
        secure = deviceHasScreenLock(context)
        onPauseOrDispose { }
    }
    SectionCard("App lock") {
        ToggleRow("Unlock with fingerprint", lockText(secure), on, { wanted ->
            auth?.confirm(if (wanted) "Turn on the app lock" else "Turn off the app lock") {
                (context.applicationContext as? VimanaApp)?.container?.lock?.unlock()
                onChange(wanted)
            }
        }, enabled = secure && auth != null)
        if (secure) Text("Alerts and the home screen widget still show while Vimana is locked.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        auth?.error?.let { ErrorText(it) }
    }
}

private fun lockText(secure: Boolean): String = when {
    !secure -> "Set a PIN, pattern or password in your phone's settings first."
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
        "Asks for your fingerprint or phone PIN when Vimana opens, and after 1 minute away. Off by default."
    else -> "Asks for your fingerprint or phone PIN when Vimana opens, and after 1 minute away. " +
        "Also blocks screenshots of Vimana. Off by default."
}
