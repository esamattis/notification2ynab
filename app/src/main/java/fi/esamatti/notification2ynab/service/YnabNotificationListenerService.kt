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
import kotlinx.coroutines.channels.Channel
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
     * Keys of notifications currently shown, seeded from [getActiveNotifications] on connection and
     * kept up to date by the post/remove callbacks. A post whose key is not active starts a new
     * notification lifetime (e.g. a second identical payment reusing a dismissed key, also after a
     * reboot), so unchanged-update suppression is applied only to keys that are already active.
     * Touched only from listener callbacks on the main thread.
     */
    private val activeKeys = HashSet<String>()

    /**
     * Posted notifications in callback order. A single consumer processes them so a quick
     * repost and its refresh cannot be reordered by independent coroutines.
     */
    private val postedEvents = Channel<PostedEvent>(Channel.UNLIMITED)

    private class PostedEvent(
        val payload: NotificationPayload,
        val notificationKey: String,
        val suppressUnchangedUpdate: Boolean,
    )

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            val processor = (applicationContext as Notification2YnabApp).container.notificationProcessor
            for (event in postedEvents) {
                processor.processIncomingNotification(
                    payload = event.payload,
                    notificationKey = event.notificationKey,
                    suppressUnchangedUpdate = event.suppressUnchangedUpdate,
                )
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationDismissBus.setConnected(true)
        activeKeys.clear()
        try {
            activeNotifications?.forEach { activeKeys.add(it.key) }
        } catch (_: Exception) {
            // Best effort: unknown keys are treated as new notifications.
        }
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
        val wasActive = !activeKeys.add(notificationKey)

        postedEvents.trySend(
            PostedEvent(
                payload = payload,
                notificationKey = notificationKey,
                suppressUnchangedUpdate = wasActive,
            ),
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        activeKeys.remove(key)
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
}
