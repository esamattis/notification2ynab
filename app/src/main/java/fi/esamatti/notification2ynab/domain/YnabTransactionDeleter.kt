package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.network.YnabApiClient
import fi.esamatti.notification2ynab.network.YnabApiResult
import fi.esamatti.notification2ynab.service.FeedbackNotifier

/**
 * Outcome of [YnabTransactionDeleter.deleteImportedTransaction].
 */
sealed interface DeleteTransactionResult {
    /** The YNAB transaction was deleted (or was already gone) and the row is now `DELETED`. */
    data object Deleted : DeleteTransactionResult

    /** The deletion could not be performed; [message] is user-facing and token-redacted. */
    data class Failed(val message: String) : DeleteTransactionResult
}

/**
 * Deletes the YNAB transaction created for a recorded notification and marks the row
 * [NotificationStatus.DELETED]. Shared by the History screen and the import feedback
 * notification's "Delete from YNAB" action.
 *
 * Only `IMPORTED` rows with a recorded YNAB transaction ID are eligible. The currently selected
 * plan in Settings is used, matching how imports and custom URLs resolve the plan. A YNAB `404`
 * is treated as success because the transaction no longer exists. On success the row's import
 * feedback notification is cancelled.
 */
class YnabTransactionDeleter(
    private val storage: NotificationStorage,
    private val settingsStore: SettingsStore,
    private val ynabApiClient: YnabApiClient,
    private val feedbackNotifier: FeedbackNotifier,
) {
    /** Deletes the YNAB transaction recorded on the notification row [notificationId]. */
    suspend fun deleteImportedTransaction(notificationId: Long): DeleteTransactionResult {
        val entry = storage.getNotificationById(notificationId)
            ?: return DeleteTransactionResult.Failed("History entry no longer exists.")
        if (entry.status == NotificationStatus.DELETED) {
            feedbackNotifier.cancelImportNotification(notificationId)
            return DeleteTransactionResult.Deleted
        }
        val transactionId = entry.ynabTransactionId?.trim()
        if (entry.status != NotificationStatus.IMPORTED || transactionId.isNullOrEmpty()) {
            return DeleteTransactionResult.Failed("This entry has no imported YNAB transaction.")
        }

        val settings = settingsStore.current()
        val token = settings.ynabApiToken.trim()
        val planId = settings.ynabPlanId?.trim().orEmpty()
        if (token.isEmpty()) {
            return DeleteTransactionResult.Failed("YNAB API token is not configured in Settings.")
        }
        if (planId.isEmpty()) {
            return DeleteTransactionResult.Failed("No YNAB budget (plan) is selected in Settings.")
        }

        val result = ynabApiClient.deleteTransaction(
            accessToken = token,
            planId = planId,
            transactionId = transactionId,
        )
        val alreadyGone = result is YnabApiResult.Failure && result.error.httpStatusCode == 404
        if (result is YnabApiResult.Failure && !alreadyGone) {
            return DeleteTransactionResult.Failed("YNAB delete failed: ${result.error.message}")
        }

        // Re-read so a concurrent update between the API call and now is not clobbered.
        val latest = storage.getNotificationById(notificationId) ?: entry
        storage.updateNotification(
            latest.copy(
                status = NotificationStatus.DELETED,
                errorMessage = null,
            ),
        )
        feedbackNotifier.cancelImportNotification(notificationId)
        return DeleteTransactionResult.Deleted
    }
}
