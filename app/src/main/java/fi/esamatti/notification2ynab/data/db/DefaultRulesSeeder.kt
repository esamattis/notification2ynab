package fi.esamatti.notification2ynab.data.db

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import fi.esamatti.notification2ynab.data.model.TransactionDirection

/**
 * Seeds default starter configuration into a newly created [AppDatabase].
 *
 * Preconfigures Google Wallet (`com.google.android.apps.walletnfcrel`) as a monitored app with a
 * disabled starter parsing rule so users can select their YNAB account, optionally narrow the card
 * pattern, and enable it without authoring the regex from scratch.
 */
object DefaultRulesSeeder {
    /** Official Android package name for Google Wallet. */
    const val GOOGLE_WALLET_PACKAGE_NAME = "com.google.android.apps.walletnfcrel"

    /** Display name for the preconfigured Google Wallet app entry. */
    const val GOOGLE_WALLET_APP_NAME = "Google Wallet"

    /**
     * Generic message regex matching Google Wallet tap-to-pay notifications such as:
     * - `€6.70 with Nordea Debit ••7494`
     * - `€4.49 with Bank Norwegian ••5998`
     * - `$12.50 with Visa ••1234`
     * - `€-5.00 with Debit ••7494` / `€−5.00 with Debit ••7494` (negative expense -> inflow; ASCII
     *   hyphen or Unicode minus)
     */
    const val GOOGLE_WALLET_MESSAGE_REGEX =
        """^[^-+−0-9]*(?<amount>[-−]?[0-9]+(?:[.,][0-9]+)?)\s+with\s+(?<card>.+)$"""

    /** Builds the starter [MonitoredAppEntity] for Google Wallet. */
    fun googleWalletApp(nowMillis: Long = System.currentTimeMillis()): MonitoredAppEntity =
        MonitoredAppEntity(
            packageName = GOOGLE_WALLET_PACKAGE_NAME,
            appName = GOOGLE_WALLET_APP_NAME,
            enabled = true,
            ignoreOngoing = true,
            ignoreGroupSummary = true,
            updatedAt = nowMillis,
        )

    /**
     * Builds the starter [ParsingRuleEntity] for Google Wallet.
     *
     * Created disabled (`enabled = false`) because no YNAB account is selected yet.
     */
    fun googleWalletRule(nowMillis: Long = System.currentTimeMillis()): ParsingRuleEntity =
        ParsingRuleEntity(
            id = 0,
            packageName = GOOGLE_WALLET_PACKAGE_NAME,
            name = GOOGLE_WALLET_APP_NAME,
            enabled = false,
            priority = 0,
            titleRegex = null,
            messageRegex = GOOGLE_WALLET_MESSAGE_REGEX,
            ignoreCase = true,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{title}}",
            memoTemplate = "[{{time}}] {{title}} ({{card}})",
            ynabAccountId = null,
            ynabAccountName = null,
            ynabFlagColor = null,
            dismissAfterImport = false,
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )

    /**
     * Returns a [RoomDatabase.Callback] that seeds starter rows once when the SQLite database is
     * first created on disk. Deleted starter rows are never re-inserted on subsequent launches.
     */
    fun databaseCallback(): RoomDatabase.Callback =
        object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                seed(db)
            }
        }

    /** Inserts the default monitored apps and starter parsing rules into [db]. */
    fun seed(db: SupportSQLiteDatabase, nowMillis: Long = System.currentTimeMillis()) {
        val app = googleWalletApp(nowMillis)
        val rule = googleWalletRule(nowMillis)

        db.execSQL(
            """
            INSERT OR IGNORE INTO monitored_apps (
                packageName, appName, enabled, ignoreOngoing, ignoreGroupSummary, updatedAt
            ) VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any>(
                app.packageName,
                app.appName,
                if (app.enabled) 1 else 0,
                if (app.ignoreOngoing) 1 else 0,
                if (app.ignoreGroupSummary) 1 else 0,
                app.updatedAt,
            ),
        )

        db.execSQL(
            """
            INSERT INTO parsing_rules (
                packageName, name, enabled, priority, titleRegex, messageRegex, ignoreCase,
                direction, payeeTemplate, memoTemplate, ynabAccountId, ynabAccountName,
                ynabFlagColor, dismissAfterImport, createdAt, updatedAt
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                rule.packageName,
                rule.name,
                if (rule.enabled) 1 else 0,
                rule.priority,
                rule.titleRegex,
                rule.messageRegex,
                if (rule.ignoreCase) 1 else 0,
                rule.direction.name,
                rule.payeeTemplate,
                rule.memoTemplate,
                rule.ynabAccountId,
                rule.ynabAccountName,
                rule.ynabFlagColor?.apiValue,
                if (rule.dismissAfterImport) 1 else 0,
                rule.createdAt,
                rule.updatedAt,
            ),
        )
    }
}
