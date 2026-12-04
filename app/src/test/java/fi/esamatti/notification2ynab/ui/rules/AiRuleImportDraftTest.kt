package fi.esamatti.notification2ynab.ui.rules

import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import fi.esamatti.notification2ynab.domain.ParsedAiRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRuleImportDraftTest {

    private val apps = listOf(
        MonitoredAppEntity(
            packageName = "com.disabled.app",
            appName = "Disabled App",
            enabled = false,
            updatedAt = 1L,
        ),
        MonitoredAppEntity(
            packageName = "com.bank.app",
            appName = "Bank App",
            enabled = true,
            updatedAt = 1L,
        ),
    )

    private val accounts = listOf(
        YnabAccountEntity(
            id = "acc-checking",
            planId = "plan-1",
            name = "Nordea Checking",
            type = "checking",
            onBudget = true,
            closed = false,
            updatedAt = 1L,
        ),
        YnabAccountEntity(
            id = "acc-visa",
            planId = "plan-1",
            name = "Visa Credit",
            type = "creditCard",
            onBudget = true,
            closed = false,
            updatedAt = 1L,
        ),
    )

    @Test
    fun `matches ynab account name case-insensitively and prefills draft enabled`() {
        val parsed = ParsedAiRule(
            packageName = "com.bank.app",
            name = "Visa purchase",
            titleRegex = "^Visa$",
            messageRegex = """(?<amount>\d+\.\d{2}) at (?<payee>.+)""",
            ignoreCase = true,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{payee}}",
            memoTemplate = "[{{time}}] {{title}}",
            ynabAccountName = "visa credit",
            ynabFlagColor = YnabFlagColor.PURPLE,
            dismissAfterImport = true,
        )

        val result = buildDraftFromAiRule(parsed, apps, accounts)
        assertNull(result.unmatchedAccountName)
        assertEquals("com.bank.app", result.draft.packageName)
        assertEquals("Visa purchase", result.draft.name)
        assertEquals("acc-visa", result.draft.ynabAccountId)
        assertEquals("Visa Credit", result.draft.ynabAccountName)
        assertEquals(YnabFlagColor.PURPLE, result.draft.ynabFlagColor)
        assertTrue(result.draft.dismissAfterImport)
        assertTrue(result.draft.enabled)
    }

    @Test
    fun `reports unmatched ynab account name and leaves draft disabled`() {
        val parsed = ParsedAiRule(
            packageName = null,
            name = "Salary",
            titleRegex = null,
            messageRegex = """Received (?<amount>\d+)""",
            ignoreCase = false,
            direction = TransactionDirection.INFLOW,
            payeeTemplate = null,
            memoTemplate = null,
            ynabAccountName = "Nonexistent Account",
            ynabFlagColor = null,
            dismissAfterImport = false,
        )

        val result = buildDraftFromAiRule(parsed, apps, accounts)
        assertEquals("Nonexistent Account", result.unmatchedAccountName)
        assertEquals("com.bank.app", result.draft.packageName)
        assertEquals("{{payee}}", result.draft.payeeTemplate)
        assertEquals(RuleDraft.DEFAULT_MEMO_TEMPLATE, result.draft.memoTemplate)
        assertNull(result.draft.ynabAccountId)
        assertNull(result.draft.ynabAccountName)
        assertFalse(result.draft.enabled)
    }

    @Test
    fun `leaves account unset and draft disabled when account name is omitted even with one open account`() {
        val parsed = ParsedAiRule(
            packageName = "com.bank.app",
            name = "Tap",
            titleRegex = null,
            messageRegex = """(?<amount>\d+\.\d{2})""",
            ignoreCase = true,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{title}}",
            memoTemplate = "",
            ynabAccountName = null,
            ynabFlagColor = null,
            dismissAfterImport = false,
        )

        val result = buildDraftFromAiRule(parsed, apps, listOf(accounts.first()))
        assertNull(result.unmatchedAccountName)
        assertNull(result.draft.ynabAccountId)
        assertNull(result.draft.ynabAccountName)
        assertEquals("", result.draft.memoTemplate)
        assertFalse(result.draft.enabled)
    }
}
