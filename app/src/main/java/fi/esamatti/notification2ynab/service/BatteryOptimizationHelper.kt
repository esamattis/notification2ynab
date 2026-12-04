package fi.esamatti.notification2ynab.service

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * Helper for checking battery optimization exemption status and directing the user to the
 * appropriate Android settings screen so the notification listener stays alive in the background.
 */
object BatteryOptimizationHelper {
    /**
     * Returns `true` if this app is currently exempt from Doze / App Standby battery optimizations,
     * or if [PowerManager] is unavailable.
     */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return true
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Opens the system dialog or settings screen to exempt this app from battery optimizations.
     *
     * Tries `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` first, falling back to the app's
     * details page and finally the global battery optimization list on OEMs that restrict the
     * direct request intent.
     */
    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val directRequestIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            packageUri,
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            context.startActivity(directRequestIntent)
            return
        } catch (_: ActivityNotFoundException) {
            // Fall back to App Info page where Battery -> Unrestricted is available.
        } catch (_: SecurityException) {
            // Fall back if device OEM restricts direct request intent.
        }

        val appDetailsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            packageUri,
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(appDetailsIntent)
        } catch (_: ActivityNotFoundException) {
            val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(listIntent)
        }
    }
}
