package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.AppSettings
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.network.CreateYnabTransactionRequest
import fi.esamatti.notification2ynab.network.YnabAccountDto
import fi.esamatti.notification2ynab.network.YnabApiClient
import fi.esamatti.notification2ynab.network.YnabApiError
import fi.esamatti.notification2ynab.network.YnabApiResult
import fi.esamatti.notification2ynab.network.YnabCreatedTransaction
import fi.esamatti.notification2ynab.network.YnabPlan
import fi.esamatti.notification2ynab.service.FeedbackNotifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [YnabTransactionDeleter]. */
class YnabTransactionDeleterTest {

    private val storage = FakeStorage()
    private val api = FakeApi()
    private val notifier = FakeNotifier()
    private val settings = FakeSettingsStore(AppSettings(ynabApiToken = "token", ynabPlanId = "plan-1"))
    private val deleter = YnabTransactionDeleter(storage, settings, api, notifier)

    @Test
    fun deletesImportedTransactionAndMarksRowDeleted() = runTest {
        storage.rows[1L] = entry(id = 1L, status = NotificationStatus.IMPORTED, txId = "tx-1")

        val result = deleter.deleteImportedTransaction(1L)

        assertEquals(DeleteTransactionResult.Deleted, result)
        assertEquals(listOf("plan-1/tx-1"), api.deleted)
        assertEquals(NotificationStatus.DELETED, storage.rows[1L]?.status)
        assertEquals(listOf(1L), notifier.cancelled)
    }

    @Test
    fun treats404AsAlreadyDeleted() = runTest {
        storage.rows[1L] = entry(id = 1L, status = NotificationStatus.IMPORTED, txId = "tx-1")
        api.result = YnabApiResult.Failure(YnabApiError.ClientError("Resource not found", 404))

        val result = deleter.deleteImportedTransaction(1L)

        assertEquals(DeleteTransactionResult.Deleted, result)
        assertEquals(NotificationStatus.DELETED, storage.rows[1L]?.status)
    }

    @Test
    fun apiFailureLeavesRowImported() = runTest {
        storage.rows[1L] = entry(id = 1L, status = NotificationStatus.IMPORTED, txId = "tx-1")
        api.result = YnabApiResult.Failure(YnabApiError.ServerError("boom", 500))

        val result = deleter.deleteImportedTransaction(1L)

        assertTrue(result is DeleteTransactionResult.Failed)
        assertEquals(NotificationStatus.IMPORTED, storage.rows[1L]?.status)
        assertTrue(notifier.cancelled.isEmpty())
    }

    @Test
    fun rejectsRowsWithoutImportedTransaction() = runTest {
        storage.rows[1L] = entry(id = 1L, status = NotificationStatus.FAILED, txId = null)

        val result = deleter.deleteImportedTransaction(1L)

        assertTrue(result is DeleteTransactionResult.Failed)
        assertTrue(api.deleted.isEmpty())
    }

    @Test
    fun requiresConfiguredPlan() = runTest {
        storage.rows[1L] = entry(id = 1L, status = NotificationStatus.IMPORTED, txId = "tx-1")
        settings.update { it.copy(ynabPlanId = null) }

        val result = deleter.deleteImportedTransaction(1L)

        assertTrue(result is DeleteTransactionResult.Failed)
        assertTrue(api.deleted.isEmpty())
    }

    private fun entry(id: Long, status: NotificationStatus, txId: String?) = RecordedNotificationEntity(
        id = id,
        packageName = "fi.example.bank",
        appName = "Bank",
        title = "Card payment",
        text = "12.34 EUR K-Market",
        bigText = null,
        payloadJson = "{}",
        notificationKey = null,
        postTime = 0L,
        receivedAt = 0L,
        status = status,
        parsedAmountMilliunits = -12340L,
        parsedPayee = "K-Market",
        ynabAccountId = "acc-1",
        ynabTransactionId = txId,
    )

    private class FakeStorage : NotificationStorage {
        val rows = mutableMapOf<Long, RecordedNotificationEntity>()
        override suspend fun getMonitoredApp(packageName: String): MonitoredAppEntity? = null
        override suspend fun getEnabledRulesForPackage(packageName: String): List<ParsingRuleEntity> = emptyList()
        override suspend fun getRuleById(id: Long): ParsingRuleEntity? = null
        override suspend fun getNotificationById(id: Long): RecordedNotificationEntity? = rows[id]
        override suspend fun findLatestByNotificationKey(notificationKey: String): RecordedNotificationEntity? = null
        override suspend fun insertNotification(entity: RecordedNotificationEntity): Long = entity.id
        override suspend fun updateNotification(entity: RecordedNotificationEntity) {
            rows[entity.id] = entity
        }
        override suspend fun findRecentDuplicate(
            accountId: String,
            amountMilliunits: Long,
            payee: String,
            sinceTimestamp: Long,
            excludeId: Long,
        ): RecordedNotificationEntity? = null
        override suspend fun findRecentByNotificationKey(
            notificationKey: String,
            amountMilliunits: Long,
            sinceTimestamp: Long,
            excludeId: Long,
        ): RecordedNotificationEntity? = null
    }

    private class FakeApi : YnabApiClient {
        val deleted = mutableListOf<String>()
        var result: YnabApiResult<Unit> = YnabApiResult.Success(Unit)
        override suspend fun getPlans(accessToken: String): YnabApiResult<List<YnabPlan>> =
            YnabApiResult.Success(emptyList())
        override suspend fun getAccounts(accessToken: String, planId: String): YnabApiResult<List<YnabAccountDto>> =
            YnabApiResult.Success(emptyList())
        override suspend fun createTransaction(
            accessToken: String,
            planId: String,
            request: CreateYnabTransactionRequest,
        ): YnabApiResult<YnabCreatedTransaction> = throw UnsupportedOperationException()
        override suspend fun deleteTransaction(
            accessToken: String,
            planId: String,
            transactionId: String,
        ): YnabApiResult<Unit> {
            deleted += "$planId/$transactionId"
            return result
        }
    }

    private class FakeNotifier : FeedbackNotifier {
        val cancelled = mutableListOf<Long>()
        override fun notifyImported(
            notificationId: Long,
            payee: String,
            amountMilliunits: Long,
            accountName: String?,
            transactionId: String,
            categoryName: String?,
            accountId: String?,
            planId: String?,
        ) = Unit
        override fun notifyFailed(appName: String, title: String?, errorMessage: String) = Unit
        override fun notifyDuplicate(
            notificationId: Long,
            payee: String,
            amountMilliunits: Long,
            originalTransactionId: String?,
            accountId: String?,
            planId: String?,
        ) = Unit
        override fun cancelImportNotification(notificationId: Long) {
            cancelled += notificationId
        }
        override fun sendTestFeedbackNotification(customUrlTemplate: String): Boolean = true
    }

    private class FakeSettingsStore(initial: AppSettings) : SettingsStore {
        private val state = MutableStateFlow(initial)
        override val settings: StateFlow<AppSettings> = state
        override fun update(transform: (AppSettings) -> AppSettings) {
            state.value = transform(state.value)
        }
    }
}
