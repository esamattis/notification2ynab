package fi.esamatti.notification2ynab.data.apps

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Metadata for an installed Android application shown in the Apps tab.
 */
data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val icon: Drawable?,
)

/**
 * Queries Android's [android.content.pm.PackageManager] for installed apps (excluding this app)
 * so the user can choose which apps to monitor.
 */
class InstalledAppsProvider(
    private val context: Context,
) {
    /** Returns all other installed apps sorted alphabetically by display label on [Dispatchers.IO]. */
    suspend fun getInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val ownPackage = context.packageName
        pm.getInstalledApplications(0)
            .asSequence()
            .filter { it.packageName != ownPackage }
            .map { appInfo ->
                val label = try {
                    pm.getApplicationLabel(appInfo).toString()
                } catch (_: Exception) {
                    appInfo.packageName
                }
                val icon = try {
                    pm.getApplicationIcon(appInfo)
                } catch (_: Exception) {
                    null
                }
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                InstalledAppInfo(
                    packageName = appInfo.packageName,
                    appName = label,
                    isSystemApp = isSystem,
                    icon = icon,
                )
            }
            .sortedBy { it.appName.lowercase() }
            .toList()
    }
}
