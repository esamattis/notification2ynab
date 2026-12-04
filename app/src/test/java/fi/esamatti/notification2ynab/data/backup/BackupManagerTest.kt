package fi.esamatti.notification2ynab.data.backup

import fi.esamatti.notification2ynab.data.db.BackupDao
import fi.esamatti.notification2ynab.data.db.DatabaseSnapshot
import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.AppSettings
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies backup export/import round trips, token exclusion, and validation of bad files. */
class BackupManagerTest {

    private val app = MonitoredAppEntity(
        packageName = "com.example.bank",
        appName = "Bank",
        enabled = true,
        ignoreOngoing = false,
        ignoreGroupSummary = true,
        updatedAt = 1_000L,
    )

    private val rule = ParsingRuleEntity(
        id = 7,
        packageName = "com.example.bank",
        name = "Card payment",
        enabled = true,
        priority = 2,
        titleRegex = null,
        messageRegex = """(?<amount>[0-9.,]+) EUR""",
        ignoreCase = false,
        direction = TransactionDirection.INFLOW,
        payeeTemplate = "{{title}}",
        memoTemplate = "{{amount}}",
        ynabAccountId = "acc-1",
        ynabAccountName = "Checking",
        ynabFlagColor = YnabFlagColor.PURPLE,
        dismissAfterImport = true,
        createdAt = 2_000L,
        updatedAt = 3_000L,
    )

    private val notification = RecordedNotificationEntity(
        id = 42,
        packageName = "com.example.bank",
        appName = "Bank",
        title = "Shop",
        text = "12.50 EUR",
        bigText = null,
        payloadJson = """{"title":"Shop"}""",
        notificationKey = "key",
        postTime = 4_000L,
        receivedAt = 5_000L,
        status = NotificationStatus.IMPORTED,
        matchedRuleId = 7,
        matchedRuleName = "Card payment",
        parsedAmountMilliunits = 12_500L,
        parsedPayee = "Shop",
        ynabAccountId = "acc-1",
        ynabTransactionId = "tx-1",
        attemptCount = 1,
    )

    private val account = YnabAccountEntity(
        id = "acc-1",
        planId = "plan-1",
        name = "Checking",
        type = "checking",
        onBudget = true,
        closed = false,
        updatedAt = 6_000L,
    )

    private val snapshot = DatabaseSnapshot(
        monitoredApps = listOf(app),
        parsingRules = listOf(rule),
        recordedNotifications = listOf(notification),
        ynabAccounts = listOf(account),
    )

    private val sourceSettings = AppSettings(
        ynabApiToken = "secret-token-value",
        ynabPlanId = "plan-1",
        ynabPlanName = "My Plan",
        duplicateWindowSeconds = 300,
        feedbackNotificationsEnabled = false,
        customUrlTemplate = "https://example.com/{transaction_id}",
        lastAccountsSyncAt = 7_000L,
    )

    @Test
    fun exportThenImportRestoresAllDataAndKeepsTargetToken() = runTest {
        val json = BackupManager(FakeBackupDao(snapshot), FakeSettingsStore(sourceSettings), "0.1.0").export()
        assertFalse("token must not be exported", json.contains("secret-token-value"))

        val targetDao = FakeBackupDao(
            DatabaseSnapshot(listOf(app.copy(packageName = "other", appName = "Other")), emptyList(), emptyList(), emptyList()),
        )
        val targetSettings = FakeSettingsStore(AppSettings(ynabApiToken = "target-token"))
        val summary = BackupManager(targetDao, targetSettings, "0.1.0").import(json)

        assertEquals(BackupImportSummary(monitoredApps = 1, parsingRules = 1, recordedNotifications = 1), summary)
        assertEquals(snapshot, targetDao.snapshot)
        assertEquals(sourceSettings.copy(ynabApiToken = "target-token"), targetSettings.current())
    }

    @Test
    fun rejectsNonBackupJson() {
        assertThrows(InvalidBackupException::class.java) { BackupCodec.decode("""{"foo": 1}""") }
        assertThrows(InvalidBackupException::class.java) { BackupCodec.decode("not json") }
        // Missing marker and collections must not decode as an empty backup that wipes data.
        assertThrows(InvalidBackupException::class.java) { BackupCodec.decode("""{"exportedAt":1}""") }
        val valid = BackupCodec.fromSnapshot(snapshot, sourceSettings, exportedAt = 1L, appVersion = null)
        assertThrows(InvalidBackupException::class.java) {
            BackupCodec.decode(BackupCodec.encode(valid.copy(format = "something-else")))
        }
    }

    @Test
    fun rejectsNewerFormatVersion() {
        val newer = BackupCodec.fromSnapshot(snapshot, sourceSettings, exportedAt = 1L, appVersion = null)
            .copy(formatVersion = BackupFile.CURRENT_FORMAT_VERSION + 1)
        val error = assertThrows(InvalidBackupException::class.java) {
            BackupCodec.decode(BackupCodec.encode(newer))
        }
        assertTrue(error.message!!.contains("newer app version"))
    }

    @Test
    fun rejectsRuleWithoutItsAppAndLeavesDataUntouched() = runTest {
        val backup = BackupCodec.fromSnapshot(
            snapshot.copy(monitoredApps = emptyList()),
            sourceSettings,
            exportedAt = 1L,
            appVersion = null,
        )
        val dao = FakeBackupDao(snapshot)
        val manager = BackupManager(dao, FakeSettingsStore(AppSettings()), null)
        try {
            manager.import(BackupCodec.encode(backup))
            throw AssertionError("expected InvalidBackupException")
        } catch (_: InvalidBackupException) {
        }
        assertEquals(snapshot, dao.snapshot)
    }

    private class FakeBackupDao(var snapshot: DatabaseSnapshot) : BackupDao {
        override suspend fun readAll(): DatabaseSnapshot = snapshot
        override suspend fun replaceAll(snapshot: DatabaseSnapshot) {
            this.snapshot = snapshot
        }

        override suspend fun getAllMonitoredApps() = snapshot.monitoredApps
        override suspend fun getAllParsingRules() = snapshot.parsingRules
        override suspend fun getAllRecordedNotifications() = snapshot.recordedNotifications
        override suspend fun getAllYnabAccounts() = snapshot.ynabAccounts
        override suspend fun deleteAllMonitoredApps() = unsupported()
        override suspend fun deleteAllRecordedNotifications() = unsupported()
        override suspend fun deleteAllYnabAccounts() = unsupported()
        override suspend fun insertMonitoredApps(apps: List<MonitoredAppEntity>) = unsupported()
        override suspend fun insertParsingRules(rules: List<ParsingRuleEntity>) = unsupported()
        override suspend fun insertRecordedNotifications(notifications: List<RecordedNotificationEntity>) =
            unsupported()

        override suspend fun insertYnabAccounts(accounts: List<YnabAccountEntity>) = unsupported()

        private fun unsupported(): Nothing = throw UnsupportedOperationException()
    }

    private class FakeSettingsStore(initial: AppSettings) : SettingsStore {
        private val state = MutableStateFlow(initial)
        override val settings: StateFlow<AppSettings> = state
        override fun update(transform: (AppSettings) -> AppSettings) {
            state.value = transform(state.value)
        }
    }
}
