package fi.esamatti.notification2ynab.service

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import fi.esamatti.notification2ynab.Notification2YnabApp
import fi.esamatti.notification2ynab.data.model.NotificationPayload
import fi.esamatti.notification2ynab.domain.MojibakeFixer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android [NotificationListenerService] that captures posted notifications from monitored apps,
 * delegates them to [fi.esamatti.notification2ynab.domain.NotificationProcessor], and dismisses
 * source notifications when requested via [NotificationDismissBus]. Text extras are passed through
 * [MojibakeFixer] to repair UTF-8 text that the source app mis-decoded as Latin-1/Windows-1252.
 */
class YnabNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dismissCollectorJob: Job? = null

    /**
     * Keys of notifications removed since they were last posted, oldest first. A later post with
     * such a key is a new notification, not an in-place update, so unchanged-update suppression is
     * skipped for it. Touched only from listener callbacks on the main thread; capped at
     * [MAX_REMOVED_KEYS] so keys that are never reposted cannot grow it without bound.
     */
    private val removedKeys = LinkedHashSet<String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationDismissBus.setConnected(true)
        dismissCollectorJob?.cancel()
        dismissCollectorJob = serviceScope.launch {
            NotificationDismissBus.dismissRequests.collect { key ->
                try {
                    cancelNotification(key)
                } catch (_: Exception) {
                    // Ignore if notification was already dismissed or listener disconnected.
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationDismissBus.setConnected(false)
        dismissCollectorJob?.cancel()
        dismissCollectorJob = null
    }

    override fun onDestroy() {
        NotificationDismissBus.setConnected(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val packageName = sbn.packageName
        if (packageName == applicationContext.packageName) return

        val notification = sbn.notification ?: return
        val extras = notification.extras
        val receivedAt = System.currentTimeMillis()

        val payload = NotificationPayload(
            packageName = packageName,
            appName = resolveAppLabel(packageName),
            title = MojibakeFixer.fix(extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()),
            text = MojibakeFixer.fix(extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()),
            bigText = MojibakeFixer.fix(extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()),
            subText = MojibakeFixer.fix(extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()),
            infoText = MojibakeFixer.fix(extras?.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()),
            summaryText = MojibakeFixer.fix(extras?.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()),
            tickerText = MojibakeFixer.fix(notification.tickerText?.toString()),
            channelId = notification.channelId,
            category = notification.category,
            groupKey = sbn.groupKey,
            isOngoing = sbn.isOngoing,
            isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            postTime = sbn.postTime,
            receivedAt = receivedAt,
            notificationId = sbn.id,
            tag = sbn.tag,
        )
        val notificationKey = sbn.key
        val wasRemoved = removedKeys.remove(notificationKey)

        serviceScope.launch {
            val container = (applicationContext as Notification2YnabApp).container
            container.notificationProcessor.processIncomingNotification(
                payload = payload,
                notificationKey = notificationKey,
                suppressUnchangedUpdate = !wasRemoved,
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        if (sbn.packageName == applicationContext.packageName) return
        removedKeys.remove(key)
        removedKeys.add(key)
        if (removedKeys.size > MAX_REMOVED_KEYS) {
            removedKeys.remove(removedKeys.first())
        }
    }

    private fun resolveAppLabel(packageName: String): String =
        try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        } catch (_: Exception) {
            packageName
        }

    private companion object {
        const val MAX_REMOVED_KEYS = 500
    }
}
