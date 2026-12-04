package fi.esamatti.notification2ynab.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Room DAO for managing monitored Android app records in `monitored_apps`. */
@Dao
interface MonitoredAppDao {
    @Query("SELECT * FROM monitored_apps ORDER BY LOWER(appName) ASC")
    fun observeAll(): Flow<List<MonitoredAppEntity>>

    @Query("SELECT * FROM monitored_apps WHERE enabled = 1 ORDER BY LOWER(appName) ASC")
    fun observeEnabled(): Flow<List<MonitoredAppEntity>>

    @Query("SELECT * FROM monitored_apps WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackageName(packageName: String): MonitoredAppEntity?

    @Query("SELECT * FROM monitored_apps ORDER BY LOWER(appName) ASC")
    suspend fun getAll(): List<MonitoredAppEntity>

    /**
     * Uses @Upsert (INSERT + ON CONFLICT UPDATE) rather than REPLACE so that
     * updating a monitored app does not trigger ON DELETE CASCADE on parsing_rules.
     */
    @Upsert
    suspend fun upsert(entity: MonitoredAppEntity)

    @Query("DELETE FROM monitored_apps WHERE packageName = :packageName")
    suspend fun deleteByPackageName(packageName: String)
}
