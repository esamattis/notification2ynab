package fi.esamatti.notification2ynab.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import fi.esamatti.notification2ynab.data.repository.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Schedules background YNAB transaction import work for recorded notifications.
 */
interface ImportScheduler {
    /**
     * Enqueues a background import job for the recorded notification with ID [notificationId].
     */
    fun scheduleImport(notificationId: Long)

    /**
     * Re-enqueues all recorded notifications currently in `PENDING` or `RETRYING` state.
     */
    fun retryAllPending()
}

/**
 * WorkManager-backed [ImportScheduler] that schedules [YnabImportWorker] with network
 * connectivity constraints and exponential retry backoff.
 */
class WorkManagerImportScheduler(
    context: Context,
    private val repository: AppRepository,
) : ImportScheduler {

    private val appContext: Context = context.applicationContext
    private val schedulerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun scheduleImport(notificationId: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<YnabImportWorker>()
            .setInputData(workDataOf(YnabImportWorker.KEY_NOTIFICATION_ID to notificationId))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            uniqueWorkName(notificationId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun retryAllPending() {
        schedulerScope.launch {
            val pending = repository.getPendingOrRetryingNotifications()
            for (entry in pending) {
                scheduleImport(entry.id)
            }
        }
    }

    companion object {
        private const val INITIAL_BACKOFF_SECONDS: Long = 30L

        /** Returns the deterministic unique WorkManager job name for [notificationId]. */
        fun uniqueWorkName(notificationId: Long): String = "ynab_import_$notificationId"
    }
}
