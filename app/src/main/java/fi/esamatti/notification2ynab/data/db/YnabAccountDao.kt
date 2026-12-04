package fi.esamatti.notification2ynab.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Room DAO for cached YNAB accounts stored in `ynab_accounts`. */
@Dao
interface YnabAccountDao {
    @Query("SELECT * FROM ynab_accounts WHERE planId = :planId ORDER BY closed ASC, onBudget DESC, LOWER(name) ASC")
    fun observeForPlan(planId: String): Flow<List<YnabAccountEntity>>

    @Query("SELECT * FROM ynab_accounts WHERE planId = :planId AND closed = 0 ORDER BY onBudget DESC, LOWER(name) ASC")
    fun observeOpenForPlan(planId: String): Flow<List<YnabAccountEntity>>

    @Query("SELECT * FROM ynab_accounts WHERE planId = :planId ORDER BY closed ASC, onBudget DESC, LOWER(name) ASC")
    suspend fun getForPlan(planId: String): List<YnabAccountEntity>

    @Query("SELECT * FROM ynab_accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): YnabAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(accounts: List<YnabAccountEntity>)

    @Query("DELETE FROM ynab_accounts WHERE planId = :planId")
    suspend fun deleteForPlan(planId: String)

    @Query("DELETE FROM ynab_accounts")
    suspend fun deleteAll()

    /** Atomically replaces all cached accounts for [planId] with [accounts]. */
    @Transaction
    suspend fun replaceForPlan(planId: String, accounts: List<YnabAccountEntity>) {
        deleteForPlan(planId)
        if (accounts.isNotEmpty()) {
            insertAll(accounts)
        }
    }
}
