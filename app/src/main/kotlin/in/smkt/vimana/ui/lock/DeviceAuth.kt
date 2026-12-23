package `in`.smkt.vimana.ui.lock

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** Lets Settings ask for the owner's fingerprint; null where there is no activity to ask from (tests, previews). */
val LocalDeviceAuth = staticCompositionLocalOf<DeviceAuth?> { null }

/** True when the phone itself has a PIN, pattern or password, which every fingerprint lock needs as its fallback. */
fun deviceHasScreenLock(context: Context): Boolean =
    context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

/**
 * Asks Android to confirm the owner by fingerprint, face or the phone's own PIN. Vimana never sees any of them, only
 * whether it worked. Create it with the activity: the result launcher must be registered before the activity starts.
 */
class DeviceAuth(private val activity: ComponentActivity) {
    /** Why the last attempt failed, for the lock screen; null after a success or a plain cancel. */
    var error by mutableStateOf<String?>(null)
        private set
    private var onSuccess: (() -> Unit)? = null

    private val pinScreen = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) succeed() else onSuccess = null
    }

    fun confirm(title: String, onSuccess: () -> Unit) {
        error = null
        this.onSuccess = onSuccess
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) prompt(title) else askOnOlderAndroid(title)
    }

    private fun succeed() {
        val done = onSuccess
        onSuccess = null
        error = null
        done?.invoke()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun prompt(title: String) {
        BiometricPrompt.Builder(activity).setTitle(title)
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            .build()
            .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = succeed()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onSuccess = null
                    val cancelled = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    error = if (cancelled) null else errString.toString()
                }
            })
    }

    @Suppress("DEPRECATION") // the replacement can't ask for fingerprint or PIN together before Android 11
    private fun askOnOlderAndroid(title: String) {
        val ask = activity.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, null)
        if (ask != null) pinScreen.launch(ask) else error = "Set a screen lock in your phone's settings first."
    }
}

/**
 * Keeps the app's contents out of the recent-apps picture while the lock is on. Android 13 can hide just that picture;
 * older versions can only do it by blocking screenshots too.
 */
fun hideFromRecents(activity: Activity, hide: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        activity.setRecentsScreenshotEnabled(!hide)
    } else if (hide) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    } else {
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
