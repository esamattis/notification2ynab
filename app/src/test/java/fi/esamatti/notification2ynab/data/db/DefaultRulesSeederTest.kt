package fi.esamatti.notification2ynab.data.db

import fi.esamatti.notification2ynab.domain.NotificationRuleEngine
import fi.esamatti.notification2ynab.domain.RuleEvaluationInput
import fi.esamatti.notification2ynab.domain.RuleMatchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * Verifies that the preconfigured Google Wallet starter rule validates cleanly and matches
 * real-world Google Wallet payment notifications while ignoring non-payment alerts.
 */
class DefaultRulesSeederTest {

    private val helsinkiZone = ZoneId.of("Europe/Helsinki")

    @Test
    fun starterRulePassesValidation() {
        val disabledRule = DefaultRulesSeeder.googleWalletRule(nowMillis = 1_789_324_009_000L)
        assertEquals(emptyList<String>(), NotificationRuleEngine.validateRule(disabledRule))

        val enabledWithAccount = disabledRule.copy(
            enabled = true,
            ynabAccountId = "acc-1",
            ynabAccountName = "Checking",
        )
        assertEquals(emptyList<String>(), NotificationRuleEngine.validateRule(enabledWithAccount))
    }

    @Test
    fun matchesRealWorldGoogleWalletNotifications() {
        val rule = DefaultRulesSeeder.googleWalletRule(nowMillis = 1_789_324_009_000L)
        val timestampMillis = Instant.parse("2026-09-13T12:06:49Z").toEpochMilli() // 15:06 Europe/Helsinki

        data class Sample(
            val title: String,
            val message: String,
            val expectedMilliunits: Long,
            val expectedCard: String,
        )

        val samples = listOf(
            Sample(
                title = "K-Market Äijälä",
                message = "€2.00 with Nordea Debit ••7494",
                expectedMilliunits = -2_000L,
                expectedCard = "Nordea Debit ••7494",
            ),
            Sample(
                title = "K-Market Äijälä",
                message = "€4.49 with Bank Norwegian ••5998",
                expectedMilliunits = -4_490L,
                expectedCard = "Bank Norwegian ••5998",
            ),
            Sample(
                title = "Prisma Seppala",
                message = "€23.72 with Nordea Debit ••7494",
                expectedMilliunits = -23_720L,
                expectedCard = "Nordea Debit ••7494",
            ),
            Sample(
                title = "Ravintola Shalimar Matkak",
                message = "€35.00 with Nordea Debit ••7494",
                expectedMilliunits = -35_000L,
                expectedCard = "Nordea Debit ••7494",
            ),
            Sample(
                title = "Coffee Shop",
                message = "$12.50 with Visa ••1234",
                expectedMilliunits = -12_500L,
                expectedCard = "Visa ••1234",
            ),
        )

        for (sample in samples) {
            val result = NotificationRuleEngine.testSingleRule(
                input = RuleEvaluationInput(
                    packageName = DefaultRulesSeeder.GOOGLE_WALLET_PACKAGE_NAME,
                    appName = DefaultRulesSeeder.GOOGLE_WALLET_APP_NAME,
                    title = sample.title,
                    message = sample.message,
                    timestampMillis = timestampMillis,
                    zoneId = helsinkiZone,
                ),
                rule = rule,
            )

            assertTrue("Expected match for '${sample.message}'", result is RuleMatchResult.Matched)
            val matched = result as RuleMatchResult.Matched
            assertEquals(sample.expectedMilliunits, matched.transaction.amountMilliunits)
            assertEquals(sample.title, matched.transaction.payeeName)
            assertEquals(
                "[15:06] ${sample.title} (${sample.expectedCard})",
                matched.transaction.memo,
            )
            assertEquals("2026-09-13", matched.transaction.dateIso)
        }
    }

    @Test
    fun negativeExpenseAmountBecomesInflow() {
        val rule = DefaultRulesSeeder.googleWalletRule(nowMillis = 1_789_324_009_000L)
        // ASCII hyphen-minus and Unicode minus sign (U+2212).
        for (message in listOf("€-5.00 with Nordea Debit ••7494", "€\u22125.00 with Nordea Debit ••7494")) {
            val result = NotificationRuleEngine.testSingleRule(
                input = RuleEvaluationInput(
                    packageName = DefaultRulesSeeder.GOOGLE_WALLET_PACKAGE_NAME,
                    appName = DefaultRulesSeeder.GOOGLE_WALLET_APP_NAME,
                    title = "Merchant Refund",
                    message = message,
                    timestampMillis = Instant.parse("2026-09-13T12:06:49Z").toEpochMilli(),
                    zoneId = helsinkiZone,
                ),
                rule = rule,
            )

            assertTrue("Expected match for '$message'", result is RuleMatchResult.Matched)
            val matched = result as RuleMatchResult.Matched
            assertEquals("Wrong amount for '$message'", 5_000L, matched.transaction.amountMilliunits)
        }
    }

    @Test
    fun ignoresNonPaymentGoogleWalletNotifications() {
        val rule = DefaultRulesSeeder.googleWalletRule(nowMillis = 1_789_324_009_000L)
        val nonPayments = listOf(
            "Tap to pay is ready",
            "Your boarding pass has been updated",
            "Loyalty card added",
        )

        for (message in nonPayments) {
            val result = NotificationRuleEngine.testSingleRule(
                input = RuleEvaluationInput(
                    packageName = DefaultRulesSeeder.GOOGLE_WALLET_PACKAGE_NAME,
                    appName = DefaultRulesSeeder.GOOGLE_WALLET_APP_NAME,
                    title = "Google Wallet",
                    message = message,
                    timestampMillis = 1_789_324_009_000L,
                    zoneId = helsinkiZone,
                ),
                rule = rule,
            )

            assertEquals("Expected NoMatch for '$message'", RuleMatchResult.NoMatch, result)
        }
    }
}
