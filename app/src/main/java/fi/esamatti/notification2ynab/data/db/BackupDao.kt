package fi.esamatti.notification2ynab.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

/** Complete contents of the Room database as read by [BackupDao.readAll]. */
data class DatabaseSnapshot(
    val monitoredApps: List<MonitoredAppEntity>,
    val parsingRules: List<ParsingRuleEntity>,
    val recordedNotifications: List<RecordedNotificationEntity>,
    val ynabAccounts: List<YnabAccountEntity>,
)

/**
 * Room DAO for whole-database backup export and restore.
 *
 * Rows are written with their original primary keys so references between rows
 * (`matchedRuleId`, `duplicateOfId`) stay valid without remapping. That is only safe because
 * [replaceAll] empties every table first.
 */
@Dao
interface BackupDao {
    @Query("SELECT * FROM monitored_apps")
    suspend fun getAllMonitoredApps(): List<MonitoredAppEntity>

    @Query("SELECT * FROM parsing_rules ORDER BY packageName ASC, priority ASC, id ASC")
    suspend fun getAllParsingRules(): List<ParsingRuleEntity>

    @Query("SELECT * FROM recorded_notifications ORDER BY id ASC")
    suspend fun getAllRecordedNotifications(): List<RecordedNotificationEntity>

    @Query("SELECT * FROM ynab_accounts")
    suspend fun getAllYnabAccounts(): List<YnabAccountEntity>

    /** Deleting monitored apps also cascade-deletes all parsing rules. */
    @Query("DELETE FROM monitored_apps")
    suspend fun deleteAllMonitoredApps()

    @Query("DELETE FROM recorded_notifications")
    suspend fun deleteAllRecordedNotifications()

    @Query("DELETE FROM ynab_accounts")
    suspend fun deleteAllYnabAccounts()

    @Insert
    suspend fun insertMonitoredApps(apps: List<MonitoredAppEntity>)

    @Insert
    suspend fun insertParsingRules(rules: List<ParsingRuleEntity>)

    @Insert
    suspend fun insertRecordedNotifications(notifications: List<RecordedNotificationEntity>)

    @Insert
    suspend fun insertYnabAccounts(accounts: List<YnabAccountEntity>)

    /** Reads every table in one transaction so the snapshot is consistent. */
    @Transaction
    suspend fun readAll(): DatabaseSnapshot =
        DatabaseSnapshot(
            monitoredApps = getAllMonitoredApps(),
            parsingRules = getAllParsingRules(),
            recordedNotifications = getAllRecordedNotifications(),
            ynabAccounts = getAllYnabAccounts(),
        )

    /**
     * Atomically replaces all database contents with [snapshot]. If any insert fails (for example
     * a rule referencing a missing monitored app), the whole transaction rolls back and the
     * existing data is kept.
     */
    @Transaction
    suspend fun replaceAll(snapshot: DatabaseSnapshot) {
        deleteAllRecordedNotifications()
        deleteAllMonitoredApps()
        deleteAllYnabAccounts()
        insertMonitoredApps(snapshot.monitoredApps)
        insertParsingRules(snapshot.parsingRules)
        insertRecordedNotifications(snapshot.recordedNotifications)
        insertYnabAccounts(snapshot.ynabAccounts)
    }
}
