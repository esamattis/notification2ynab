package fi.esamatti.notification2ynab.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import kotlinx.coroutines.flow.Flow

/**
 * Aggregated count of recorded notifications grouped by originating package name.
 */
data class PackageNotificationCount(
    val packageName: String,
    val count: Int,
)

/** Room DAO for recording, querying, deduplicating, and pruning notification history. */
@Dao
interface RecordedNotificationDao {
    @Query(
        """
        SELECT packageName, COUNT(*) AS count
        FROM recorded_notifications
        GROUP BY packageName
        """
    )
    fun observeCountsByPackage(): Flow<List<PackageNotificationCount>>

    @Query("SELECT * FROM recorded_notifications ORDER BY receivedAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<RecordedNotificationEntity>>

    @Query(
        """
        SELECT * FROM recorded_notifications
        WHERE status = :status
        ORDER BY receivedAt DESC, id DESC
        LIMIT :limit
        """
    )
    fun observeByStatus(status: NotificationStatus, limit: Int = 200): Flow<List<RecordedNotificationEntity>>

    @Query("SELECT * FROM recorded_notifications WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<RecordedNotificationEntity?>

    @Query(
        """
        SELECT * FROM recorded_notifications
        WHERE packageName = :packageName
        ORDER BY receivedAt DESC, id DESC
        LIMIT :limit
        """
    )
    fun observeRecentForPackage(packageName: String, limit: Int = 20): Flow<List<RecordedNotificationEntity>>

    @Query(
        """
        SELECT * FROM recorded_notifications
        WHERE packageName = :packageName
        ORDER BY receivedAt DESC, id DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentForPackage(packageName: String, limit: Int = 20): List<RecordedNotificationEntity>

    @Query("SELECT * FROM recorded_notifications WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RecordedNotificationEntity?

    /**
     * Finds the newest non-test recorded notification with the given Android [notificationKey],
     * used to detect and silently ignore in-place notification updates with unchanged content.
     */
    @Query(
        """
        SELECT * FROM recorded_notifications
        WHERE isTest = 0
          AND notificationKey = :notificationKey
        ORDER BY receivedAt DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun findLatestByNotificationKey(notificationKey: String): RecordedNotificationEntity?

    @Query(
        """
        SELECT * FROM recorded_notifications
        WHERE status IN ('PENDING', 'RETRYING')
        ORDER BY receivedAt ASC, id ASC
        """
    )
    suspend fun getPendingOrRetrying(): List<RecordedNotificationEntity>

    /**
     * Finds the newest non-test imported or queued notification matching [accountId],
     * [amountMilliunits], and case-insensitive [payee] at or after [sinceTimestamp], excluding
     * row [excludeId].
     */
    @Query(
        """
        SELECT * FROM recorded_notifications
        WHERE isTest = 0
          AND status IN ('IMPORTED', 'PENDING', 'RETRYING')
          AND ynabAccountId = :accountId
          AND parsedAmountMilliunits = :amountMilliunits
          AND LOWER(COALESCE(parsedPayee, '')) = LOWER(:payee)
          AND receivedAt >= :sinceTimestamp
          AND id != :excludeId
        ORDER BY receivedAt DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun findRecentDuplicate(
        accountId: String,
        amountMilliunits: Long,
        payee: String,
        sinceTimestamp: Long,
        excludeId: Long = -1L,
    ): RecordedNotificationEntity?

    /**
     * Finds the newest non-test notification recorded under the same Android [notificationKey]
     * with the same [amountMilliunits] at or after [sinceTimestamp], excluding row [excludeId],
     * whose transaction was sent to YNAB or is on its way there (`IMPORTED`, `PENDING`,
     * `RETRYING`), was already suppressed as a repeat (`DUPLICATE`), or was deleted from YNAB by
     * the user (`DELETED`, so a re-post cannot bring back a transaction the user removed).
     *
     * Used to catch apps such as Google Wallet that re-post the same notification (same key, new
     * `postTime`, sometimes a renamed merchant) long after the original.
     */
    @Query(
        """
        SELECT * FROM recorded_notifications
        WHERE isTest = 0
          AND notificationKey = :notificationKey
          AND status IN ('IMPORTED', 'PENDING', 'RETRYING', 'DUPLICATE', 'DELETED')
          AND parsedAmountMilliunits = :amountMilliunits
          AND receivedAt >= :sinceTimestamp
          AND id != :excludeId
        ORDER BY receivedAt DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun findRecentByNotificationKey(
        notificationKey: String,
        amountMilliunits: Long,
        sinceTimestamp: Long,
        excludeId: Long = -1L,
    ): RecordedNotificationEntity?

    @Insert
    suspend fun insert(entity: RecordedNotificationEntity): Long

    @Update
    suspend fun update(entity: RecordedNotificationEntity)

    @Query("DELETE FROM recorded_notifications WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM recorded_notifications WHERE receivedAt < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM recorded_notifications")
    suspend fun deleteAll()
}
