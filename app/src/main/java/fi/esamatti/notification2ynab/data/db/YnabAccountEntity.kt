package fi.esamatti.notification2ynab.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "ynab_accounts",
    indices = [
        Index(value = ["planId"]),
    ],
)
data class YnabAccountEntity(
    @PrimaryKey
    val id: String,
    val planId: String,
    val name: String,
    val type: String,
    val onBudget: Boolean,
    val closed: Boolean,
    val updatedAt: Long,
)
