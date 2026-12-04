package fi.esamatti.notification2ynab.service

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * Helper for checking Android notification listener access (`enabled_notification_listeners`)
 * and launching the system Notification Access settings screen.
 */
object NotificationAccessHelper {
    /**
     * Returns `true` if this app's package is currently enabled in Android's
     * `enabled_notification_listeners` secure setting.
     */
    fun isNotificationAccessGranted(context: Context): Boolean =
        NotificationManagerCompat
            .getEnabledListenerPackages(context)
            .contains(context.packageName)

    /**
     * Creates an [Intent] that opens the system Notification Listener Settings screen.
     */
    fun createNotificationAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
