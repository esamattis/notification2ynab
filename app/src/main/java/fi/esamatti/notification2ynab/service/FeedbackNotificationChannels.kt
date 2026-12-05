package fi.esamatti.notification2ynab.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Registers the feedback notification channels used by [AndroidFeedbackNotifier] and opens their
 * Android system settings pages.
 *
 * Android lets only the user change a channel's sound, vibration and importance once the channel
 * exists, so the app links to the system settings page instead of offering its own sound picker.
 */
object FeedbackNotificationChannels {

    /** A feedback channel the user can customize, with the label shown in Settings. */
    enum class Channel(val id: String, val label: String) {
        SUCCESS(AndroidFeedbackNotifier.CHANNEL_IMPORT_SUCCESS, "Success"),
        FAILURE(AndroidFeedbackNotifier.CHANNEL_IMPORT_FAILURE, "Failure"),
        DUPLICATE(AndroidFeedbackNotifier.CHANNEL_IMPORT_DUPLICATE, "Duplicate"),
    }

    /**
     * Creates the feedback channels. Safe to call repeatedly: Android ignores re-creation of an
     * existing channel except for its name and description, so user-chosen sounds are kept.
     */
    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val channels = listOf(
            NotificationChannel(
                AndroidFeedbackNotifier.CHANNEL_IMPORT_SUCCESS,
                "YNAB Import Success",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Shown when a notification is successfully imported into YNAB."
            },
            NotificationChannel(
                AndroidFeedbackNotifier.CHANNEL_IMPORT_FAILURE,
                "YNAB Import Failure",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Shown when parsing or importing a transaction into YNAB fails."
            },
            NotificationChannel(
                AndroidFeedbackNotifier.CHANNEL_IMPORT_DUPLICATE,
                "Duplicate Notifications",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shown when a duplicate notification is ignored within the duplicate window."
            },
        )
        manager.createNotificationChannels(channels)
    }

    /**
     * Opens the system settings page for [channel], where the user can change its sound.
     *
     * Creates the channels first, because the page is empty for a channel that does not exist yet
     * (channels are otherwise created lazily on the first feedback notification). Falls back to the
     * app's notification settings on devices that do not handle the per-channel intent.
     */
    fun openSettings(context: Context, channel: Channel) {
        ensureCreated(context)
        val channelIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channel.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(channelIntent)
        } catch (_: ActivityNotFoundException) {
            val appIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(appIntent)
        }
    }
}
