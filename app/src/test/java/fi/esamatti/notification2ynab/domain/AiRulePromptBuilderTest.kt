package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRulePromptBuilderTest {

    @Test
    fun `prompt includes notifications, matching existing rules, open accounts, and multi-block instructions`() {
        val notifications = listOf(
            RecordedNotificationEntity(
                id = 1,
                packageName = "com.example.bank",
                appName = "Example Bank",
                title = "Card purchase",
                text = "Short text",
                bigText = "Paid 14,90 € at Coffee Shop with Visa 1234",
                payloadJson = "{}",
                notificationKey = null,
                postTime = 2_000L,
                receivedAt = 2_100L,
                status = NotificationStatus.UNMATCHED,
            ),
            RecordedNotificationEntity(
                id = 2,
                packageName = "com.example.bank",
                appName = "Example Bank",
                title = "Refund",
                text = "Refunded 5,00 € from Bakery",
                bigText = null,
                payloadJson = "{}",
                notificationKey = null,
                postTime = 1_000L,
                receivedAt = 1_100L,
                status = NotificationStatus.FAILED,
                matchedRuleName = "Old Bank Rule",
                errorMessage = "Could not parse amount",
            ),
        )

        val existingRules = listOf(
            ParsingRuleEntity(
                id = 10,
                packageName = "com.example.bank",
                name = "Old Bank Rule",
                enabled = true,
                priority = 0,
                titleRegex = null,
                messageRegex = """Paid (?<amount>\d+,\d{2})""",
                ignoreCase = true,
                direction = TransactionDirection.EXPENSE,
                payeeTemplate = "{{title}}",
                memoTemplate = "[{{time}}] {{message}}",
                ynabAccountId = "acc-1",
                ynabAccountName = "Checking",
                ynabFlagColor = YnabFlagColor.ORANGE,
                dismissAfterImport = false,
                createdAt = 100L,
                updatedAt = 100L,
            ),
            ParsingRuleEntity(
                id = 11,
                packageName = "com.other.app",
                name = "Unrelated App Rule",
                enabled = true,
                priority = 0,
                titleRegex = null,
                messageRegex = """(?<amount>\d+)""",
                ignoreCase = true,
                direction = TransactionDirection.EXPENSE,
                payeeTemplate = "{{title}}",
                memoTemplate = "",
                createdAt = 100L,
                updatedAt = 100L,
            ),
        )

        val accounts = listOf(
            YnabAccountEntity(
                id = "acc-1",
                planId = "plan-1",
                name = "Checking",
                type = "checking",
                onBudget = true,
                closed = false,
                updatedAt = 100L,
            ),
            YnabAccountEntity(
                id = "acc-2",
                planId = "plan-1",
                name = "Old Closed Card",
                type = "creditCard",
                onBudget = true,
                closed = true,
                updatedAt = 100L,
            ),
        )

        val prompt = AiRulePromptBuilder.buildPrompt(
            notifications = notifications,
            existingRules = existingRules,
            openYnabAccounts = accounts,
        )

        assertTrue(prompt.contains("com.example.bank"))
        assertTrue(prompt.contains("Paid 14,90 € at Coffee Shop with Visa 1234"))
        assertTrue(prompt.contains("Short text"))
        assertTrue(prompt.contains("Refunded 5,00 € from Bakery"))
        assertTrue(prompt.contains("FAILED"))
        assertFalse(prompt.contains("Could not parse amount"))
        assertTrue(prompt.contains("Old Bank Rule"))
        assertFalse(prompt.contains("Unrelated App Rule"))
        assertTrue(prompt.contains("- Checking"))
        assertFalse(prompt.contains("Old Closed Card"))
        assertTrue(prompt.contains("separate copyable `json` code block"))
        assertTrue(prompt.contains("edited, reordered, disabled, or removed"))
        assertTrue(prompt.contains("NO underscores"))

        // Verify the embedded schema example itself decodes cleanly via AiRuleJsonCodec
        val exampleBlock = Regex("""## Rule JSON format\r?\n(```json[\s\S]*?```)""")
            .find(prompt)
            ?.groupValues
            ?.get(1)
        assertTrue("Expected embedded Rule JSON format example block", exampleBlock != null)
        assertTrue(AiRuleJsonCodec.decode(exampleBlock!!) is AiRuleParseResult.Success)
    }
}
