package fi.esamatti.notification2ynab.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import fi.esamatti.notification2ynab.data.model.NotificationStatus

/**
 * Recorded notification captured from a monitored app (or created via synthetic Test Notification),
 * along with its rule-matching output, YNAB import status, retry counters, and error details.
 */
@Entity(
    tableName = "recorded_notifications",
    indices = [
        Index(value = ["receivedAt"]),
        Index(value = ["status"]),
        Index(value = ["packageName"]),
    ],
)
data class RecordedNotificationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val payloadJson: String,
    val notificationKey: String?,
    val postTime: Long,
    val receivedAt: Long,
    val status: NotificationStatus,
    val matchedRuleId: Long? = null,
    val matchedRuleName: String? = null,
    val parsedAmountMilliunits: Long? = null,
    val parsedPayee: String? = null,
    val parsedMemo: String? = null,
    val ynabAccountId: String? = null,
    val ynabAccountName: String? = null,
    /** Category YNAB auto-assigned on import; `null` when uncategorized or not yet imported. */
    val ynabCategoryName: String? = null,
    val ynabTransactionId: String? = null,
    val duplicateOfId: Long? = null,
    val errorMessage: String? = null,
    val attemptCount: Int = 0,
    val lastAttemptAt: Long? = null,
    val isTest: Boolean = false,
)
