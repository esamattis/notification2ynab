package fi.esamatti.notification2ynab.data.db

import androidx.room.TypeConverter
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor

class Converters {
    @TypeConverter
    fun fromNotificationStatus(status: NotificationStatus): String = status.name

    @TypeConverter
    fun toNotificationStatus(value: String): NotificationStatus =
        NotificationStatus.entries.firstOrNull { it.name == value } ?: NotificationStatus.UNMATCHED

    @TypeConverter
    fun fromTransactionDirection(direction: TransactionDirection): String = direction.name

    @TypeConverter
    fun toTransactionDirection(value: String): TransactionDirection =
        TransactionDirection.entries.firstOrNull { it.name == value } ?: TransactionDirection.EXPENSE

    @TypeConverter
    fun fromYnabFlagColor(flagColor: YnabFlagColor?): String? = flagColor?.apiValue

    @TypeConverter
    fun toYnabFlagColor(value: String?): YnabFlagColor? = YnabFlagColor.fromApiValue(value)
}
