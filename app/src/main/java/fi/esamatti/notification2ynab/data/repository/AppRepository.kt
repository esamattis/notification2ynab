package fi.esamatti.notification2ynab.data.repository

import fi.esamatti.notification2ynab.data.db.AppDatabase
import fi.esamatti.notification2ynab.data.db.MonitoredAppDao
import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.PackageNotificationCount
import fi.esamatti.notification2ynab.data.db.PackageRuleCount
import fi.esamatti.notification2ynab.data.db.ParsingRuleDao
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationDao
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountDao
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import kotlinx.coroutines.flow.Flow

/**
 * Repository facade over the Room DAOs for monitored apps, parsing rules, recorded notifications,
 * and cached YNAB accounts.
 */
class AppRepository(
    private val monitoredAppDao: MonitoredAppDao,
    private val parsingRuleDao: ParsingRuleDao,
    private val recordedNotificationDao: RecordedNotificationDao,
    private val ynabAccountDao: YnabAccountDao,
) {
    constructor(database: AppDatabase) : this(
        monitoredAppDao = database.monitoredAppDao(),
        parsingRuleDao = database.parsingRuleDao(),
        recordedNotificationDao = database.recordedNotificationDao(),
        ynabAccountDao = database.ynabAccountDao(),
    )

    // --- Monitored apps ---

    fun observeMonitoredApps(): Flow<List<MonitoredAppEntity>> = monitoredAppDao.observeAll()

    fun observeEnabledMonitoredApps(): Flow<List<MonitoredAppEntity>> = monitoredAppDao.observeEnabled()

    suspend fun getMonitoredApp(packageName: String): MonitoredAppEntity? =
        monitoredAppDao.getByPackageName(packageName)

    suspend fun getAllMonitoredApps(): List<MonitoredAppEntity> = monitoredAppDao.getAll()

    suspend fun upsertMonitoredApp(entity: MonitoredAppEntity) {
        monitoredAppDao.upsert(entity)
    }

    suspend fun setMonitoredAppEnabled(
        packageName: String,
        appName: String,
        enabled: Boolean,
        now: Long = System.currentTimeMillis(),
    ) {
        val existing = monitoredAppDao.getByPackageName(packageName)
        val updated = existing?.copy(
            appName = appName,
            enabled = enabled,
            updatedAt = now,
        ) ?: MonitoredAppEntity(
            packageName = packageName,
            appName = appName,
            enabled = enabled,
            updatedAt = now,
        )
        monitoredAppDao.upsert(updated)
    }

    suspend fun updateMonitoredAppFilters(
        packageName: String,
        ignoreOngoing: Boolean,
        ignoreGroupSummary: Boolean,
        now: Long = System.currentTimeMillis(),
    ) {
        val existing = monitoredAppDao.getByPackageName(packageName) ?: return
        monitoredAppDao.upsert(
            existing.copy(
                ignoreOngoing = ignoreOngoing,
                ignoreGroupSummary = ignoreGroupSummary,
                updatedAt = now,
            )
        )
    }

    suspend fun deleteMonitoredApp(packageName: String) {
        monitoredAppDao.deleteByPackageName(packageName)
    }

    // --- Parsing rules ---

    fun observeAllRules(): Flow<List<ParsingRuleEntity>> = parsingRuleDao.observeAll()

    fun observeRulesForPackage(packageName: String): Flow<List<ParsingRuleEntity>> =
        parsingRuleDao.observeForPackage(packageName)

    fun observeRuleCountsByPackage(): Flow<List<PackageRuleCount>> =
        parsingRuleDao.observeCountsByPackage()

    suspend fun getRuleById(id: Long): ParsingRuleEntity? = parsingRuleDao.getById(id)

    suspend fun getRulesForPackage(packageName: String): List<ParsingRuleEntity> =
        parsingRuleDao.getForPackage(packageName)

    suspend fun getEnabledRulesForPackage(packageName: String): List<ParsingRuleEntity> =
        parsingRuleDao.getEnabledForPackage(packageName)

    /**
     * Inserts a new rule (assigning `maxPriority + 1` for its package) or updates an existing rule.
     */
    suspend fun saveRule(rule: ParsingRuleEntity): Long {
        return if (rule.id == 0L) {
            val nextPriority = (parsingRuleDao.getMaxPriorityForPackage(rule.packageName) ?: -1) + 1
            parsingRuleDao.insert(rule.copy(priority = nextPriority))
        } else {
            parsingRuleDao.update(rule)
            rule.id
        }
    }

    suspend fun setRuleEnabled(
        id: Long,
        enabled: Boolean,
        now: Long = System.currentTimeMillis(),
    ) {
        parsingRuleDao.updateEnabled(id = id, enabled = enabled, updatedAt = now)
    }

    suspend fun reorderRules(
        orderedRuleIds: List<Long>,
        now: Long = System.currentTimeMillis(),
    ) {
        parsingRuleDao.reorderPriorities(orderedRuleIds = orderedRuleIds, updatedAt = now)
    }

    suspend fun deleteRule(id: Long) {
        parsingRuleDao.deleteById(id)
    }

    // --- Recorded notifications ---

    /** Observes the total number of recorded notifications grouped by originating package name. */
    fun observeNotificationCountsByPackage(): Flow<List<PackageNotificationCount>> =
        recordedNotificationDao.observeCountsByPackage()

    fun observeRecentNotifications(limit: Int = 200): Flow<List<RecordedNotificationEntity>> =
        recordedNotificationDao.observeRecent(limit)

    fun observeNotificationsByStatus(
        status: NotificationStatus,
        limit: Int = 200,
    ): Flow<List<RecordedNotificationEntity>> =
        recordedNotificationDao.observeByStatus(status, limit)

    fun observeNotificationById(id: Long): Flow<RecordedNotificationEntity?> =
        recordedNotificationDao.observeById(id)

    fun observeRecentNotificationsForPackage(
        packageName: String,
        limit: Int = 20,
    ): Flow<List<RecordedNotificationEntity>> =
        recordedNotificationDao.observeRecentForPackage(packageName, limit)

    suspend fun getRecentNotificationsForPackage(
        packageName: String,
        limit: Int = 20,
    ): List<RecordedNotificationEntity> =
        recordedNotificationDao.getRecentForPackage(packageName, limit)

    suspend fun getNotificationById(id: Long): RecordedNotificationEntity? =
        recordedNotificationDao.getById(id)

    /** Returns the newest non-test notification recorded for Android [notificationKey], if any. */
    suspend fun findLatestNotificationByKey(notificationKey: String): RecordedNotificationEntity? =
        recordedNotificationDao.findLatestByNotificationKey(notificationKey)

    suspend fun getPendingOrRetryingNotifications(): List<RecordedNotificationEntity> =
        recordedNotificationDao.getPendingOrRetrying()

    suspend fun findRecentDuplicate(
        accountId: String,
        amountMilliunits: Long,
        payee: String,
        sinceTimestamp: Long,
        excludeId: Long = -1L,
    ): RecordedNotificationEntity? =
        recordedNotificationDao.findRecentDuplicate(
            accountId = accountId,
            amountMilliunits = amountMilliunits,
            payee = payee,
            sinceTimestamp = sinceTimestamp,
            excludeId = excludeId,
        )

    /**
     * Returns the newest non-test row recorded under [notificationKey] with [amountMilliunits]
     * since [sinceTimestamp] that already reached YNAB (or was suppressed or deleted), if any.
     * See [fi.esamatti.notification2ynab.data.db.RecordedNotificationDao.findRecentByNotificationKey].
     */
    suspend fun findRecentNotificationByKey(
        notificationKey: String,
        amountMilliunits: Long,
        sinceTimestamp: Long,
        excludeId: Long = -1L,
    ): RecordedNotificationEntity? =
        recordedNotificationDao.findRecentByNotificationKey(
            notificationKey = notificationKey,
            amountMilliunits = amountMilliunits,
            sinceTimestamp = sinceTimestamp,
            excludeId = excludeId,
        )

    suspend fun insertNotification(entity: RecordedNotificationEntity): Long =
        recordedNotificationDao.insert(entity)

    suspend fun updateNotification(entity: RecordedNotificationEntity) {
        recordedNotificationDao.update(entity)
    }

    suspend fun deleteNotification(id: Long) {
        recordedNotificationDao.deleteById(id)
    }

    suspend fun pruneNotificationsOlderThan(cutoffMillis: Long): Int =
        recordedNotificationDao.deleteOlderThan(cutoffMillis)

    suspend fun clearNotifications() {
        recordedNotificationDao.deleteAll()
    }

    // --- Cached YNAB accounts ---

    fun observeYnabAccounts(planId: String): Flow<List<YnabAccountEntity>> =
        ynabAccountDao.observeForPlan(planId)

    fun observeOpenYnabAccounts(planId: String): Flow<List<YnabAccountEntity>> =
        ynabAccountDao.observeOpenForPlan(planId)

    suspend fun getYnabAccounts(planId: String): List<YnabAccountEntity> =
        ynabAccountDao.getForPlan(planId)

    suspend fun getYnabAccountById(id: String): YnabAccountEntity? =
        ynabAccountDao.getById(id)

    suspend fun replaceYnabAccountsForPlan(
        planId: String,
        accounts: List<YnabAccountEntity>,
    ) {
        ynabAccountDao.replaceForPlan(planId = planId, accounts = accounts)
    }

    suspend fun clearYnabAccounts() {
        ynabAccountDao.deleteAll()
    }
}
