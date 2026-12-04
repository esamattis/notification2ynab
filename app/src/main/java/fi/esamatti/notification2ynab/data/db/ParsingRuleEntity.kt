package fi.esamatti.notification2ynab.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor

/**
 * User-authored regex and template rule converting notifications from [packageName] into YNAB
 * transactions. Rules for a package are evaluated in `priority ASC, id ASC` order and cascade-delete
 * when the parent [MonitoredAppEntity] is deleted.
 */
@Entity(
    tableName = "parsing_rules",
    foreignKeys = [
        ForeignKey(
            entity = MonitoredAppEntity::class,
            parentColumns = ["packageName"],
            childColumns = ["packageName"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["packageName"]),
    ],
)
data class ParsingRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val packageName: String,
    val name: String,
    val enabled: Boolean = false,
    val priority: Int = 0,
    val titleRegex: String? = null,
    val messageRegex: String? = null,
    val ignoreCase: Boolean = true,
    val direction: TransactionDirection = TransactionDirection.EXPENSE,
    val payeeTemplate: String,
    val memoTemplate: String,
    val ynabAccountId: String? = null,
    val ynabAccountName: String? = null,
    val ynabFlagColor: YnabFlagColor? = null,
    val dismissAfterImport: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)
