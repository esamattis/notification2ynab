package fi.esamatti.notification2ynab.data.backup

import fi.esamatti.notification2ynab.data.db.BackupDao
import fi.esamatti.notification2ynab.data.settings.SettingsStore

/** Row counts restored by [BackupManager.import]. */
data class BackupImportSummary(
    val monitoredApps: Int,
    val parsingRules: Int,
    val recordedNotifications: Int,
)

/**
 * Exports the whole app state (database and non-secret settings) to backup JSON and restores it.
 *
 * Import replaces everything: existing apps, rules, history and cached accounts are deleted.
 * The YNAB Personal Access Token is never exported, and import keeps the token already on the
 * device. Restored PENDING/RETRYING notifications are not scheduled automatically; the user can
 * retry them from History.
 */
class BackupManager(
    private val backupDao: BackupDao,
    private val settingsStore: SettingsStore,
    private val appVersion: String?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Returns backup JSON for the current database and settings. */
    suspend fun export(): String {
        val backup = BackupCodec.fromSnapshot(
            snapshot = backupDao.readAll(),
            settings = settingsStore.current(),
            exportedAt = clock(),
            appVersion = appVersion,
        )
        return BackupCodec.encode(backup)
    }

    /**
     * Validates backup [text] and replaces all app data with it.
     *
     * @throws InvalidBackupException if the backup is invalid; existing data is then left untouched.
     */
    suspend fun import(text: String): BackupImportSummary {
        val backup = BackupCodec.decode(text)
        val snapshot = BackupCodec.toSnapshot(backup)
        backupDao.replaceAll(snapshot)
        settingsStore.update { BackupCodec.applySettings(it, backup.settings) }
        return BackupImportSummary(
            monitoredApps = snapshot.monitoredApps.size,
            parsingRules = snapshot.parsingRules.size,
            recordedNotifications = snapshot.recordedNotifications.size,
        )
    }
}
