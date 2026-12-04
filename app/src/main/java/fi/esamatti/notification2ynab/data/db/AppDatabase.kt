package fi.esamatti.notification2ynab.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        MonitoredAppEntity::class,
        ParsingRuleEntity::class,
        RecordedNotificationEntity::class,
        YnabAccountEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun monitoredAppDao(): MonitoredAppDao
    abstract fun parsingRuleDao(): ParsingRuleDao
    abstract fun recordedNotificationDao(): RecordedNotificationDao
    abstract fun ynabAccountDao(): YnabAccountDao

    companion object {
        const val DATABASE_NAME = "notification2ynab.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DATABASE_NAME,
            ).build()
    }
}
