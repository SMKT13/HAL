package `in`.smkt.vimana.data

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** What in Android's own settings stops Vimana's phone alerts. */
enum class AlertBlock { APP, CHANNEL }

/** Android's side of the "Phone notifications" switch: Vimana's own switch can be on while Android drops every alert. */
object PhoneAlerts {
    /** Null when alerts get through. Android 13 and later start with notifications off until you allow them. */
    fun block(context: Context): AlertBlock? = when {
        !permitted(context) || !NotificationManagerCompat.from(context).areNotificationsEnabled() -> AlertBlock.APP
        channelOff(context) -> AlertBlock.CHANNEL
        else -> null
    }

    fun permitted(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** The channel exists only after the first alert; before that there is nothing to block. */
    private fun channelOff(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(AlertRepository.CHANNEL)
            ?.importance == NotificationManager.IMPORTANCE_NONE

    /** Vimana's page in Android's notification settings; before Android 8 only the app's details page can be opened. */
    fun settingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        }
}
