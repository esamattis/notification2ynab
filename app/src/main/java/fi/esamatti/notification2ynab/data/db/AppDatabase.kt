package fi.esamatti.notification2ynab.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Room database persisting monitored apps, parsing rules, recorded notification history,
 * and cached YNAB accounts.
 */
@Database(
    entities = [
        MonitoredAppEntity::class,
        ParsingRuleEntity::class,
        RecordedNotificationEntity::class,
        YnabAccountEntity::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // v2: RecordedNotificationEntity.ynabCategoryName (nullable column).
        AutoMigration(from = 1, to = 2),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun monitoredAppDao(): MonitoredAppDao
    abstract fun parsingRuleDao(): ParsingRuleDao
    abstract fun recordedNotificationDao(): RecordedNotificationDao
    abstract fun ynabAccountDao(): YnabAccountDao
    abstract fun backupDao(): BackupDao

    companion object {
        /** File name of the local SQLite database. */
        const val DATABASE_NAME = "notification2ynab.db"

        /** Builds the production [AppDatabase] instance for [context]. */
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DATABASE_NAME,
            )
                .addCallback(DefaultRulesSeeder.databaseCallback())
                .build()
    }
}
