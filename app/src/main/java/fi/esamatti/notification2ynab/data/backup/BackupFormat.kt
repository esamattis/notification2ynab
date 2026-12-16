package fi.esamatti.notification2ynab.data.backup

import fi.esamatti.notification2ynab.data.db.DatabaseSnapshot
import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.AppSettings
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Top-level JSON backup document.
 *
 * The YNAB Personal Access Token is deliberately never part of a backup, so a backup file can be
 * stored or shared without exposing credentials. Database rows keep their primary keys so
 * references between rows survive a full restore.
 *
 * Every property except [appVersion] is required when decoding, so an unrelated or truncated
 * JSON file cannot pass as an empty backup and wipe the existing data.
 *
 * @property format Constant marker identifying the file as a Notification2YNAB backup.
 * @property formatVersion Backup schema version; bump it when the format changes incompatibly.
 */
@Serializable
data class BackupFile(
    val format: String,
    val formatVersion: Int,
    val exportedAt: Long,
    val appVersion: String? = null,
    val settings: BackupSettings,
    val monitoredApps: List<BackupMonitoredApp>,
    val parsingRules: List<BackupParsingRule>,
    val recordedNotifications: List<BackupRecordedNotification>,
    val ynabAccounts: List<BackupYnabAccount>,
) {
    companion object {
        const val FORMAT_ID = "notification2ynab-backup"
        const val CURRENT_FORMAT_VERSION = 1
    }
}

/** Non-secret subset of [AppSettings] included in a backup. */
@Serializable
data class BackupSettings(
    val ynabPlanId: String? = null,
    val ynabPlanName: String? = null,
    val duplicateWindowSeconds: Int = AppSettings.DEFAULT_DUPLICATE_WINDOW_SECONDS,
    val feedbackNotificationsEnabled: Boolean = true,
    val customUrlTemplate: String = "",
    val lastAccountsSyncAt: Long? = null,
)

/** Backup representation of [MonitoredAppEntity]. */
@Serializable
data class BackupMonitoredApp(
    val packageName: String,
    val appName: String,
    val enabled: Boolean,
    val ignoreOngoing: Boolean = true,
    val ignoreGroupSummary: Boolean = true,
    val updatedAt: Long,
)

/** Backup representation of [ParsingRuleEntity]; enums are stored by name. */
@Serializable
data class BackupParsingRule(
    val id: Long,
    val packageName: String,
    val name: String,
    val enabled: Boolean = false,
    val priority: Int = 0,
    val titleRegex: String? = null,
    val messageRegex: String? = null,
    val ignoreCase: Boolean = true,
    val direction: String = TransactionDirection.EXPENSE.name,
    val payeeTemplate: String,
    val memoTemplate: String,
    val ynabAccountId: String? = null,
    val ynabAccountName: String? = null,
    val ynabFlagColor: String? = null,
    val dismissAfterImport: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Backup representation of [RecordedNotificationEntity]; [status] is stored by name. */
@Serializable
data class BackupRecordedNotification(
    val id: Long,
    val packageName: String,
    val appName: String,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val payloadJson: String,
    val notificationKey: String? = null,
    val postTime: Long,
    val receivedAt: Long,
    val status: String,
    val matchedRuleId: Long? = null,
    val matchedRuleName: String? = null,
    val parsedAmountMilliunits: Long? = null,
    val parsedPayee: String? = null,
    val parsedMemo: String? = null,
    val ynabAccountId: String? = null,
    val ynabAccountName: String? = null,
    val ynabCategoryName: String? = null,
    val ynabTransactionId: String? = null,
    val duplicateOfId: Long? = null,
    val errorMessage: String? = null,
    val attemptCount: Int = 0,
    val lastAttemptAt: Long? = null,
    val isTest: Boolean = false,
)

/** Backup representation of a cached [YnabAccountEntity]. */
@Serializable
data class BackupYnabAccount(
    val id: String,
    val planId: String,
    val name: String,
    val type: String,
    val onBudget: Boolean,
    val closed: Boolean,
    val updatedAt: Long,
)

/** Thrown when a file cannot be read as a supported Notification2YNAB backup. */
class InvalidBackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Encodes and decodes [BackupFile] JSON and maps it to and from Room entities. */
object BackupCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    /** Serializes [backup] to pretty-printed JSON. */
    fun encode(backup: BackupFile): String = json.encodeToString(BackupFile.serializer(), backup)

    /**
     * Parses and validates backup [text].
     *
     * @throws InvalidBackupException if the text is not JSON, not a Notification2YNAB backup, from a
     *   newer unsupported format version, or contains rules whose app is missing.
     */
    fun decode(text: String): BackupFile {
        val backup = try {
            json.decodeFromString(BackupFile.serializer(), text)
        } catch (e: SerializationException) {
            throw InvalidBackupException("The file is not a valid Notification2YNAB backup.", e)
        } catch (e: IllegalArgumentException) {
            throw InvalidBackupException("The file is not a valid Notification2YNAB backup.", e)
        }
        if (backup.format != BackupFile.FORMAT_ID) {
            throw InvalidBackupException("The file is not a Notification2YNAB backup.")
        }
        if (backup.formatVersion > BackupFile.CURRENT_FORMAT_VERSION) {
            throw InvalidBackupException(
                "The backup was made by a newer app version (format ${backup.formatVersion}). Update the app first.",
            )
        }
        val packages = backup.monitoredApps.map { it.packageName }.toSet()
        val orphan = backup.parsingRules.firstOrNull { it.packageName !in packages }
        if (orphan != null) {
            throw InvalidBackupException(
                "Rule \"${orphan.name}\" refers to app ${orphan.packageName}, which is missing from the backup.",
            )
        }
        return backup
    }

    /** Builds a [BackupFile] from database [snapshot] and [settings], omitting the API token. */
    fun fromSnapshot(
        snapshot: DatabaseSnapshot,
        settings: AppSettings,
        exportedAt: Long,
        appVersion: String?,
    ): BackupFile = BackupFile(
        format = BackupFile.FORMAT_ID,
        formatVersion = BackupFile.CURRENT_FORMAT_VERSION,
        exportedAt = exportedAt,
        appVersion = appVersion,
        settings = BackupSettings(
            ynabPlanId = settings.ynabPlanId,
            ynabPlanName = settings.ynabPlanName,
            duplicateWindowSeconds = settings.duplicateWindowSeconds,
            feedbackNotificationsEnabled = settings.feedbackNotificationsEnabled,
            customUrlTemplate = settings.customUrlTemplate,
            lastAccountsSyncAt = settings.lastAccountsSyncAt,
        ),
        monitoredApps = snapshot.monitoredApps.map { it.toBackup() },
        parsingRules = snapshot.parsingRules.map { it.toBackup() },
        recordedNotifications = snapshot.recordedNotifications.map { it.toBackup() },
        ynabAccounts = snapshot.ynabAccounts.map { it.toBackup() },
    )

    /** Converts [backup] rows back into Room entities. */
    fun toSnapshot(backup: BackupFile): DatabaseSnapshot = DatabaseSnapshot(
        monitoredApps = backup.monitoredApps.map { it.toEntity() },
        parsingRules = backup.parsingRules.map { it.toEntity() },
        recordedNotifications = backup.recordedNotifications.map { it.toEntity() },
        ynabAccounts = backup.ynabAccounts.map { it.toEntity() },
    )

    /**
     * Applies backed-up [settings] on top of [current], keeping the current API token because
     * backups never contain one.
     */
    fun applySettings(current: AppSettings, settings: BackupSettings): AppSettings = current.copy(
        ynabPlanId = settings.ynabPlanId,
        ynabPlanName = settings.ynabPlanName,
        duplicateWindowSeconds = settings.duplicateWindowSeconds.coerceAtLeast(0),
        feedbackNotificationsEnabled = settings.feedbackNotificationsEnabled,
        customUrlTemplate = settings.customUrlTemplate,
        lastAccountsSyncAt = settings.lastAccountsSyncAt,
    )
}

private fun MonitoredAppEntity.toBackup() = BackupMonitoredApp(
    packageName = packageName,
    appName = appName,
    enabled = enabled,
    ignoreOngoing = ignoreOngoing,
    ignoreGroupSummary = ignoreGroupSummary,
    updatedAt = updatedAt,
)

private fun BackupMonitoredApp.toEntity() = MonitoredAppEntity(
    packageName = packageName,
    appName = appName,
    enabled = enabled,
    ignoreOngoing = ignoreOngoing,
    ignoreGroupSummary = ignoreGroupSummary,
    updatedAt = updatedAt,
)

private fun ParsingRuleEntity.toBackup() = BackupParsingRule(
    id = id,
    packageName = packageName,
    name = name,
    enabled = enabled,
    priority = priority,
    titleRegex = titleRegex,
    messageRegex = messageRegex,
    ignoreCase = ignoreCase,
    direction = direction.name,
    payeeTemplate = payeeTemplate,
    memoTemplate = memoTemplate,
    ynabAccountId = ynabAccountId,
    ynabAccountName = ynabAccountName,
    ynabFlagColor = ynabFlagColor?.apiValue,
    dismissAfterImport = dismissAfterImport,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun BackupParsingRule.toEntity() = ParsingRuleEntity(
    id = id,
    packageName = packageName,
    name = name,
    enabled = enabled,
    priority = priority,
    titleRegex = titleRegex,
    messageRegex = messageRegex,
    ignoreCase = ignoreCase,
    direction = TransactionDirection.entries.firstOrNull { it.name == direction }
        ?: throw InvalidBackupException("Rule \"$name\" has unknown direction \"$direction\"."),
    payeeTemplate = payeeTemplate,
    memoTemplate = memoTemplate,
    ynabAccountId = ynabAccountId,
    ynabAccountName = ynabAccountName,
    ynabFlagColor = YnabFlagColor.fromApiValue(ynabFlagColor),
    dismissAfterImport = dismissAfterImport,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun RecordedNotificationEntity.toBackup() = BackupRecordedNotification(
    id = id,
    packageName = packageName,
    appName = appName,
    title = title,
    text = text,
    bigText = bigText,
    payloadJson = payloadJson,
    notificationKey = notificationKey,
    postTime = postTime,
    receivedAt = receivedAt,
    status = status.name,
    matchedRuleId = matchedRuleId,
    matchedRuleName = matchedRuleName,
    parsedAmountMilliunits = parsedAmountMilliunits,
    parsedPayee = parsedPayee,
    parsedMemo = parsedMemo,
    ynabAccountId = ynabAccountId,
    ynabAccountName = ynabAccountName,
    ynabCategoryName = ynabCategoryName,
    ynabTransactionId = ynabTransactionId,
    duplicateOfId = duplicateOfId,
    errorMessage = errorMessage,
    attemptCount = attemptCount,
    lastAttemptAt = lastAttemptAt,
    isTest = isTest,
)

private fun BackupRecordedNotification.toEntity() = RecordedNotificationEntity(
    id = id,
    packageName = packageName,
    appName = appName,
    title = title,
    text = text,
    bigText = bigText,
    payloadJson = payloadJson,
    notificationKey = notificationKey,
    postTime = postTime,
    receivedAt = receivedAt,
    status = NotificationStatus.entries.firstOrNull { it.name == status } ?: NotificationStatus.UNMATCHED,
    matchedRuleId = matchedRuleId,
    matchedRuleName = matchedRuleName,
    parsedAmountMilliunits = parsedAmountMilliunits,
    parsedPayee = parsedPayee,
    parsedMemo = parsedMemo,
    ynabAccountId = ynabAccountId,
    ynabAccountName = ynabAccountName,
    ynabCategoryName = ynabCategoryName,
    ynabTransactionId = ynabTransactionId,
    duplicateOfId = duplicateOfId,
    errorMessage = errorMessage,
    attemptCount = attemptCount,
    lastAttemptAt = lastAttemptAt,
    isTest = isTest,
)

private fun YnabAccountEntity.toBackup() = BackupYnabAccount(
    id = id,
    planId = planId,
    name = name,
    type = type,
    onBudget = onBudget,
    closed = closed,
    updatedAt = updatedAt,
)

private fun BackupYnabAccount.toEntity() = YnabAccountEntity(
    id = id,
    planId = planId,
    name = name,
    type = type,
    onBudget = onBudget,
    closed = closed,
    updatedAt = updatedAt,
)
