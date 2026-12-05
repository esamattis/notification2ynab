package fi.esamatti.notification2ynab.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import fi.esamatti.notification2ynab.Notification2YnabApp
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.network.CreateYnabTransactionRequest
import fi.esamatti.notification2ynab.network.YnabApiResult
import fi.esamatti.notification2ynab.service.NotificationDismissBus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * WorkManager [CoroutineWorker] that posts a parsed [RecordedNotificationEntity] to the YNAB REST
 * API, updates its delivery status in Room, optionally dismisses the source notification, and
 * emits local feedback notifications.
 *
 * Retry semantics:
 * - Already-`IMPORTED` rows short-circuit with [Result.success] to keep retries idempotent.
 * - Missing configuration or parsed fields fail immediately without retrying.
 * - Retryable API errors (`429`, `5xx`, transport/network failures) mark the row `RETRYING` and
 *   return [Result.retry] up to [MAX_RETRIES] attempts; non-retryable errors or exhausted retries
 *   mark the row `FAILED` and notify the user.
 */
class YnabImportWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val notificationId = inputData.getLong(KEY_NOTIFICATION_ID, -1L)
        if (notificationId <= 0L) {
            return Result.failure()
        }

        val container = (applicationContext as Notification2YnabApp).container
        val repository = container.repository
        val feedbackNotifier = container.feedbackNotifier
        val entry = repository.getNotificationById(notificationId) ?: return Result.success()

        if (entry.status == NotificationStatus.IMPORTED) {
            return Result.success()
        }

        val settings = container.settingsStore.current()
        val now = System.currentTimeMillis()

        val token = settings.ynabApiToken.trim()
        val planId = settings.ynabPlanId?.trim().orEmpty()
        val accountId = entry.ynabAccountId?.trim().orEmpty()
        val amountMilliunits = entry.parsedAmountMilliunits
        val payeeName = entry.parsedPayee?.trim().orEmpty()

        val validationError = when {
            token.isBlank() -> "YNAB API token is not configured in Settings."
            planId.isBlank() -> "No YNAB budget (plan) is selected in Settings."
            accountId.isBlank() -> "Transaction is missing a target YNAB account."
            amountMilliunits == null -> "Transaction is missing a parsed amount."
            payeeName.isBlank() -> "Transaction is missing a parsed payee."
            else -> null
        }

        if (validationError != null) {
            markFailed(
                repository = repository,
                entry = entry,
                errorMessage = validationError,
                now = now,
            )
            feedbackNotifier.notifyFailed(
                appName = entry.appName,
                title = entry.title,
                errorMessage = validationError,
            )
            return Result.failure()
        }

        val matchedRule = entry.matchedRuleId?.let { repository.getRuleById(it) }
        val eventTimestamp = entry.postTime.takeIf { it > 0L } ?: entry.receivedAt
        val dateIso = Instant.ofEpochMilli(eventTimestamp)
            .atZone(ZoneId.systemDefault())
            .format(DATE_FORMATTER)

        val request = CreateYnabTransactionRequest(
            accountId = accountId,
            date = dateIso,
            amountMilliunits = amountMilliunits!!,
            payeeName = payeeName,
            memo = entry.parsedMemo?.takeIf { it.isNotBlank() },
            flagColor = matchedRule?.ynabFlagColor,
            cleared = "uncleared",
            approved = false,
        )

        val attemptCount = entry.attemptCount + 1
        val attemptTimestamp = System.currentTimeMillis()

        return when (val apiResult = container.ynabApiClient.createTransaction(token, planId, request)) {
            is YnabApiResult.Success -> {
                val created = apiResult.value
                val resolvedAccountName = entry.ynabAccountName?.takeIf { it.isNotBlank() }
                    ?: created.accountName.takeIf { it.isNotBlank() }

                repository.updateNotification(
                    entry.copy(
                        status = NotificationStatus.IMPORTED,
                        ynabCategoryName = created.categoryName,
                        ynabTransactionId = created.id,
                        ynabAccountName = resolvedAccountName,
                        errorMessage = null,
                        attemptCount = attemptCount,
                        lastAttemptAt = attemptTimestamp,
                    ),
                )

                if (
                    matchedRule?.dismissAfterImport == true &&
                    !entry.notificationKey.isNullOrBlank() &&
                    !entry.isTest
                ) {
                    NotificationDismissBus.requestDismiss(entry.notificationKey)
                }

                feedbackNotifier.notifyImported(
                    notificationId = entry.id,
                    payee = payeeName,
                    amountMilliunits = amountMilliunits,
                    accountName = resolvedAccountName,
                    categoryName = created.categoryName,
                    transactionId = created.id,
                    accountId = accountId,
                    planId = planId,
                )
                Result.success()
            }

            is YnabApiResult.Failure -> {
                val error = apiResult.error
                if (error.shouldRetry && runAttemptCount < MAX_RETRIES) {
                    repository.updateNotification(
                        entry.copy(
                            status = NotificationStatus.RETRYING,
                            errorMessage = error.message,
                            attemptCount = attemptCount,
                            lastAttemptAt = attemptTimestamp,
                        ),
                    )
                    Result.retry()
                } else {
                    repository.updateNotification(
                        entry.copy(
                            status = NotificationStatus.FAILED,
                            errorMessage = error.message,
                            attemptCount = attemptCount,
                            lastAttemptAt = attemptTimestamp,
                        ),
                    )
                    feedbackNotifier.notifyFailed(
                        appName = entry.appName,
                        title = entry.title,
                        errorMessage = error.message,
                    )
                    Result.failure()
                }
            }
        }
    }

    private suspend fun markFailed(
        repository: fi.esamatti.notification2ynab.data.repository.AppRepository,
        entry: RecordedNotificationEntity,
        errorMessage: String,
        now: Long,
    ) {
        repository.updateNotification(
            entry.copy(
                status = NotificationStatus.FAILED,
                errorMessage = errorMessage,
                attemptCount = entry.attemptCount + 1,
                lastAttemptAt = now,
            ),
        )
    }

    companion object {
        /** WorkManager input data key for the `recorded_notifications.id` row to import. */
        const val KEY_NOTIFICATION_ID: String = "notification_id"

        /** Maximum number of WorkManager retry attempts before permanently marking a row `FAILED`. */
        const val MAX_RETRIES: Int = 5

        private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    }
}
