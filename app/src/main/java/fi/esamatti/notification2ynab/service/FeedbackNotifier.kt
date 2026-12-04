package fi.esamatti.notification2ynab.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fi.esamatti.notification2ynab.MainActivity
import fi.esamatti.notification2ynab.R
import fi.esamatti.notification2ynab.data.model.renderCustomTransactionUrl
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.domain.AmountParser
import java.util.concurrent.atomic.AtomicInteger

/**
 * Posts local Android feedback notifications for YNAB import outcomes (success, failure,
 * and duplicate suppression) and test notifications from Settings.
 */
interface FeedbackNotifier {
    /**
     * Notifies the user that a transaction was successfully imported into YNAB.
     *
     * [categoryName] is the category YNAB auto-assigned, shown when present.
     *
     * Tapping the notification opens the rendered custom transaction URL if configured,
     * otherwise [MainActivity].
     */
    fun notifyImported(
        payee: String,
        amountMilliunits: Long,
        accountName: String?,
        transactionId: String,
        categoryName: String? = null,
        accountId: String? = null,
        planId: String? = null,
    )

    /**
     * Notifies the user that parsing or importing a notification into YNAB failed.
     */
    fun notifyFailed(
        appName: String,
        title: String?,
        errorMessage: String,
    )

    /**
     * Notifies the user that a matching notification was ignored as a recent duplicate.
     *
     * Tapping opens the original transaction's custom URL when [originalTransactionId] and
     * a custom URL template are both present, otherwise [MainActivity].
     */
    fun notifyDuplicate(
        payee: String,
        amountMilliunits: Long,
        originalTransactionId: String?,
        accountId: String? = null,
        planId: String? = null,
    )

    /**
     * Posts a sample import feedback notification using placeholder IDs so the user can verify
     * notification permission and test tapping [customUrlTemplate] directly from Settings.
     *
     * Returns `true` if posted, or `false` if notification permission is not granted.
     */
    fun sendTestFeedbackNotification(customUrlTemplate: String): Boolean
}

/**
 * Android [NotificationManagerCompat] implementation of [FeedbackNotifier].
 *
 * Registers three notification channels (`import_success`, `import_failure`, `import_duplicate`)
 * and silently no-ops when feedback notifications are disabled in [SettingsStore] or when
 * Android 13+ `POST_NOTIFICATIONS` permission is not granted.
 */
class AndroidFeedbackNotifier(
    context: Context,
    private val settingsStore: SettingsStore,
) : FeedbackNotifier {

    private val appContext: Context = context.applicationContext
    private val nextNotificationId = AtomicInteger(INITIAL_NOTIFICATION_ID)

    override fun notifyImported(
        payee: String,
        amountMilliunits: Long,
        accountName: String?,
        transactionId: String,
        categoryName: String?,
        accountId: String?,
        planId: String?,
    ) {
        val settings = settingsStore.current()
        if (!settings.feedbackNotificationsEnabled || !hasNotificationPermission()) return

        ensureChannelsCreated()
        val notificationId = nextNotificationId.getAndIncrement()
        val formattedAmount = AmountParser.formatMilliunits(amountMilliunits)
        val destination = accountName?.takeIf { it.isNotBlank() } ?: "YNAB"
        val category = categoryName?.takeIf { it.isNotBlank() }
        val contentText = if (category != null) {
            "$formattedAmount -> $destination · $category"
        } else {
            "$formattedAmount -> $destination"
        }
        val tapIntent = buildTransactionTapPendingIntent(
            customUrlTemplate = settings.customUrlTemplate,
            transactionId = transactionId,
            accountId = accountId,
            planId = planId,
            requestCode = notificationId,
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_IMPORT_SUCCESS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Imported: $payee")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        postNotification(notificationId, notification)
    }

    override fun notifyFailed(
        appName: String,
        title: String?,
        errorMessage: String,
    ) {
        val settings = settingsStore.current()
        if (!settings.feedbackNotificationsEnabled || !hasNotificationPermission()) return

        ensureChannelsCreated()
        val notificationId = nextNotificationId.getAndIncrement()
        val contentText = if (!title.isNullOrBlank()) {
            "$title: $errorMessage"
        } else {
            errorMessage
        }
        val tapIntent = buildMainActivityPendingIntent(requestCode = notificationId)

        val notification = NotificationCompat.Builder(appContext, CHANNEL_IMPORT_FAILURE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("YNAB import failed ($appName)")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        postNotification(notificationId, notification)
    }

    override fun notifyDuplicate(
        payee: String,
        amountMilliunits: Long,
        originalTransactionId: String?,
        accountId: String?,
        planId: String?,
    ) {
        val settings = settingsStore.current()
        if (!settings.feedbackNotificationsEnabled || !hasNotificationPermission()) return

        ensureChannelsCreated()
        val notificationId = nextNotificationId.getAndIncrement()
        val formattedAmount = AmountParser.formatMilliunits(amountMilliunits)
        val tapIntent = buildTransactionTapPendingIntent(
            customUrlTemplate = settings.customUrlTemplate,
            transactionId = originalTransactionId,
            accountId = accountId,
            planId = planId,
            requestCode = notificationId,
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_IMPORT_DUPLICATE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Duplicate ignored: $payee")
            .setContentText("$formattedAmount (already imported recently)")
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        postNotification(notificationId, notification)
    }

    override fun sendTestFeedbackNotification(customUrlTemplate: String): Boolean {
        if (!hasNotificationPermission()) return false

        ensureChannelsCreated()
        val settings = settingsStore.current()
        val notificationId = nextNotificationId.getAndIncrement()
        val planId = settings.ynabPlanId?.takeIf { it.isNotBlank() } ?: TEST_PLAN_ID
        val renderedUrl = renderCustomTransactionUrl(
            template = customUrlTemplate,
            transactionId = TEST_TRANSACTION_ID,
            accountId = TEST_ACCOUNT_ID,
            planId = planId,
        )
        val tapIntent = buildTransactionTapPendingIntent(
            customUrlTemplate = customUrlTemplate,
            transactionId = TEST_TRANSACTION_ID,
            accountId = TEST_ACCOUNT_ID,
            planId = planId,
            requestCode = notificationId,
        )
        val contentText = if (renderedUrl != null) {
            "Tap to open: $renderedUrl"
        } else {
            "-12.34 -> Checking (tap to open app)"
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_IMPORT_SUCCESS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Test import: Sample Coffee")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        postNotification(notificationId, notification)
        return true
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return true
    }

    private fun ensureChannelsCreated() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val channels = listOf(
            NotificationChannel(
                CHANNEL_IMPORT_SUCCESS,
                "YNAB Import Success",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Shown when a notification is successfully imported into YNAB."
            },
            NotificationChannel(
                CHANNEL_IMPORT_FAILURE,
                "YNAB Import Failure",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Shown when parsing or importing a transaction into YNAB fails."
            },
            NotificationChannel(
                CHANNEL_IMPORT_DUPLICATE,
                "Duplicate Notifications",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shown when a duplicate notification is ignored within the duplicate window."
            },
        )
        manager.createNotificationChannels(channels)
    }

    private fun buildTransactionTapPendingIntent(
        customUrlTemplate: String,
        transactionId: String?,
        accountId: String?,
        planId: String?,
        requestCode: Int,
    ): PendingIntent {
        val renderedUrl = transactionId?.let { txId ->
            renderCustomTransactionUrl(
                template = customUrlTemplate,
                transactionId = txId,
                accountId = accountId,
                planId = planId,
            )
        }
        if (renderedUrl != null) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(renderedUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return PendingIntent.getActivity(
                appContext,
                requestCode,
                viewIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return buildMainActivityPendingIntent(requestCode)
    }

    private fun buildMainActivityPendingIntent(requestCode: Int): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    @SuppressLint("MissingPermission")
    private fun postNotification(notificationId: Int, notification: android.app.Notification) {
        NotificationManagerCompat.from(appContext).notify(notificationId, notification)
    }

    companion object {
        /** Notification channel ID for successful YNAB transaction imports. */
        const val CHANNEL_IMPORT_SUCCESS: String = "import_success"

        /** Notification channel ID for failed parsing or YNAB import attempts. */
        const val CHANNEL_IMPORT_FAILURE: String = "import_failure"

        /** Notification channel ID for suppressed duplicate notifications. */
        const val CHANNEL_IMPORT_DUPLICATE: String = "import_duplicate"

        private const val INITIAL_NOTIFICATION_ID: Int = 1000
        private const val TEST_TRANSACTION_ID: String = "test-transaction-id"
        private const val TEST_ACCOUNT_ID: String = "test-account-id"
        private const val TEST_PLAN_ID: String = "test-plan-id"
    }
}
