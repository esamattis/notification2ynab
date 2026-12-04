package fi.esamatti.notification2ynab.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persisted monitoring configuration for an Android app identified by [packageName].
 * Deleting a row cascades to its child [ParsingRuleEntity] rows.
 */
@Entity(tableName = "monitored_apps")
data class MonitoredAppEntity(
    @PrimaryKey
    val packageName: String,
    val appName: String,
    val enabled: Boolean,
    val ignoreOngoing: Boolean = true,
    val ignoreGroupSummary: Boolean = true,
    val updatedAt: Long,
)
