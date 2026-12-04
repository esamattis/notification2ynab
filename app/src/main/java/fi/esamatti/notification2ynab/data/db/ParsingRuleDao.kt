package fi.esamatti.notification2ynab.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Aggregated total and enabled parsing rule counts grouped by package name. */
data class PackageRuleCount(
    val packageName: String,
    val totalCount: Int,
    val enabledCount: Int,
)

/** Room DAO for CRUD and priority reordering on `parsing_rules`. */
@Dao
interface ParsingRuleDao {
    @Query("SELECT * FROM parsing_rules ORDER BY packageName ASC, priority ASC, id ASC")
    fun observeAll(): Flow<List<ParsingRuleEntity>>

    @Query("SELECT * FROM parsing_rules WHERE packageName = :packageName ORDER BY priority ASC, id ASC")
    fun observeForPackage(packageName: String): Flow<List<ParsingRuleEntity>>

    @Query(
        """
        SELECT packageName,
               COUNT(*) AS totalCount,
               SUM(CASE WHEN enabled = 1 THEN 1 ELSE 0 END) AS enabledCount
        FROM parsing_rules
        GROUP BY packageName
        """
    )
    fun observeCountsByPackage(): Flow<List<PackageRuleCount>>

    @Query("SELECT * FROM parsing_rules WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ParsingRuleEntity?

    @Query("SELECT * FROM parsing_rules WHERE packageName = :packageName ORDER BY priority ASC, id ASC")
    suspend fun getForPackage(packageName: String): List<ParsingRuleEntity>

    @Query(
        """
        SELECT * FROM parsing_rules
        WHERE packageName = :packageName AND enabled = 1
        ORDER BY priority ASC, id ASC
        """
    )
    suspend fun getEnabledForPackage(packageName: String): List<ParsingRuleEntity>

    @Query("SELECT MAX(priority) FROM parsing_rules WHERE packageName = :packageName")
    suspend fun getMaxPriorityForPackage(packageName: String): Int?

    @Insert
    suspend fun insert(rule: ParsingRuleEntity): Long

    @Update
    suspend fun update(rule: ParsingRuleEntity)

    @Query("UPDATE parsing_rules SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateEnabled(id: Long, enabled: Boolean, updatedAt: Long)

    @Query("UPDATE parsing_rules SET priority = :priority, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updatePriority(id: Long, priority: Int, updatedAt: Long)

    /**
     * Atomically assigns contiguous `0..N-1` priority values matching the order of
     * [orderedRuleIds].
     */
    @Transaction
    suspend fun reorderPriorities(orderedRuleIds: List<Long>, updatedAt: Long) {
        orderedRuleIds.forEachIndexed { index, ruleId ->
            updatePriority(id = ruleId, priority = index, updatedAt = updatedAt)
        }
    }

    @Query("DELETE FROM parsing_rules WHERE id = :id")
    suspend fun deleteById(id: Long)
}
