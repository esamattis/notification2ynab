package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.model.NotificationPayload
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRuleEngineTest {
    private val helsinkiZone = ZoneId.of("Europe/Helsinki")
    // 2026-09-13 15:26:45 EEST (UTC+3) -> 2026-09-13, 15:26
    private val sampleTimestampMillis = Instant.parse("2026-09-13T12:26:45Z").toEpochMilli()

    private fun nordeaRules(): List<ParsingRuleEntity> = listOf(
        // Deliberately out of priority order to verify sorting by priority ASC, id ASC
        ParsingRuleEntity(
            id = 4,
            packageName = "fi.nordea.mobilebank",
            name = "Nordea fallback",
            enabled = true,
            priority = 2,
            titleRegex = null,
            messageRegex = """Maksoit (?<amount>[0-9,]+) EUR(?: \([^)]+ USD\))? saajalle (?<payee>.*)""",
            ignoreCase = false,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{payee}}",
            memoTemplate = "[{{time}}] {{payee}}",
            ynabAccountId = "acc-nordea-unknown",
            ynabAccountName = "Unknown",
            ynabFlagColor = YnabFlagColor.RED,
            dismissAfterImport = false,
            createdAt = 1L,
            updatedAt = 1L,
        ),
        ParsingRuleEntity(
            id = 8,
            packageName = "fi.nordea.mobilebank",
            name = "Nordea Apple",
            enabled = true,
            priority = 0,
            titleRegex = null,
            messageRegex = """Maksoit (?<amount>[0-9,]+) EUR(?: \([^)]+ USD\))? saajalle (?<payee>Apple\.com)""",
            ignoreCase = true,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{payee}}",
            memoTemplate = "[{{time}}] {{payee}}",
            ynabAccountId = "acc-nordea-mc",
            ynabAccountName = "Nordea Mastercard",
            ynabFlagColor = YnabFlagColor.GREEN,
            dismissAfterImport = true,
            createdAt = 1L,
            updatedAt = 1L,
        ),
        ParsingRuleEntity(
            id = 9,
            packageName = "fi.nordea.mobilebank",
            name = "Nordea PayPal",
            enabled = true,
            priority = 1,
            titleRegex = null,
            messageRegex = """Maksoit (?<amount>[0-9,]+) EUR(?: \([^)]+ USD\))? saajalle .*paypal.*""",
            ignoreCase = true,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "Paypal",
            memoTemplate = "[{{time}}] {{message}}",
            ynabAccountId = "acc-nordea-mc",
            ynabAccountName = "Nordea Mastercard",
            ynabFlagColor = YnabFlagColor.GREEN,
            dismissAfterImport = false,
            createdAt = 1L,
            updatedAt = 1L,
        ),
    )

    private fun googleWalletRules(): List<ParsingRuleEntity> = listOf(
        ParsingRuleEntity(
            id = 6,
            packageName = "com.google.android.apps.walletnfcrel",
            name = "Google Wallet Debit",
            enabled = true,
            priority = 0,
            titleRegex = null,
            messageRegex = """^€(?<amount>[0-9]+(?:[.,][0-9]+)?) with Nordea Debit.*7494$""",
            ignoreCase = true,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{title}}",
            memoTemplate = "[{{time}}] {{title}}",
            ynabAccountId = "acc-nordea-debit",
            ynabAccountName = "Nordea Korttitili 65",
            ynabFlagColor = YnabFlagColor.GREEN,
            dismissAfterImport = true,
            createdAt = 1L,
            updatedAt = 1L,
        ),
        ParsingRuleEntity(
            id = 7,
            packageName = "com.google.android.apps.walletnfcrel",
            name = "Google Wallet Norwegian",
            enabled = true,
            priority = 1,
            titleRegex = null,
            messageRegex = """€(?<amount>[0-9]+(?:[.,][0-9]+)?) with Bank Norwegian.*5998""",
            ignoreCase = true,
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{title}}",
            memoTemplate = "[{{time}}] {{title}}",
            ynabAccountId = "acc-norwegian-visa",
            ynabAccountName = "Norwegian Visa",
            ynabFlagColor = YnabFlagColor.GREEN,
            dismissAfterImport = false,
            createdAt = 1L,
            updatedAt = 1L,
        ),
    )

    @Test
    fun `matches specific Nordea Apple rule before fallback rule`() {
        val input = RuleEvaluationInput(
            packageName = "fi.nordea.mobilebank",
            appName = "Nordea",
            title = "Korttimaksu",
            message = "Maksoit 9,99 EUR saajalle Apple.com/bill",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )

        val result = NotificationRuleEngine.evaluateRules(input, nordeaRules())
        assertTrue(result is RuleMatchResult.Matched)
        val matched = result as RuleMatchResult.Matched
        assertEquals("Nordea Apple", matched.rule.name)
        assertEquals(-9990L, matched.transaction.amountMilliunits)
        assertEquals("Apple.com", matched.transaction.payeeName)
        assertEquals("[15:26] Apple.com", matched.transaction.memo)
        assertEquals("2026-09-13", matched.transaction.dateIso)
        assertEquals("15:26", matched.transaction.clockTime)
        assertEquals("acc-nordea-mc", matched.transaction.ynabAccountId)
        assertEquals("Nordea Mastercard", matched.transaction.ynabAccountName)
        assertEquals(YnabFlagColor.GREEN, matched.transaction.flagColor)
        assertTrue(matched.transaction.dismissAfterImport)
    }

    @Test
    fun `matches Nordea PayPal rule case-insensitively before fallback`() {
        val input = RuleEvaluationInput(
            packageName = "fi.nordea.mobilebank",
            appName = "Nordea",
            title = "Korttimaksu",
            message = "Maksoit 15,99 EUR saajalle PAYPAL *NETFLIX COM",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )

        val result = NotificationRuleEngine.evaluateRules(input, nordeaRules())
        assertTrue(result is RuleMatchResult.Matched)
        val matched = result as RuleMatchResult.Matched
        assertEquals("Nordea PayPal", matched.rule.name)
        assertEquals(-15990L, matched.transaction.amountMilliunits)
        assertEquals("Paypal", matched.transaction.payeeName)
        assertEquals("[15:26] Maksoit 15,99 EUR saajalle PAYPAL *NETFLIX COM", matched.transaction.memo)
    }

    @Test
    fun `matches Nordea fallback rule for regular grocery and integer-euro purchases`() {
        val groceryInput = RuleEvaluationInput(
            packageName = "fi.nordea.mobilebank",
            appName = "Nordea",
            title = "Korttimaksu",
            message = "Maksoit 2,00 EUR saajalle K-Market Äijälä",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )
        val groceryMatch = NotificationRuleEngine.evaluateRules(groceryInput, nordeaRules()) as RuleMatchResult.Matched
        assertEquals("Nordea fallback", groceryMatch.rule.name)
        assertEquals(-2000L, groceryMatch.transaction.amountMilliunits)
        assertEquals("K-Market Äijälä", groceryMatch.transaction.payeeName)
        assertEquals(YnabFlagColor.RED, groceryMatch.transaction.flagColor)

        val wholeEuroInput = groceryInput.copy(
            message = "Maksoit 65 EUR saajalle ABC CarWash Palokka",
        )
        val wholeEuroMatch = NotificationRuleEngine.evaluateRules(wholeEuroInput, nordeaRules()) as RuleMatchResult.Matched
        assertEquals(-65000L, wholeEuroMatch.transaction.amountMilliunits)
        assertEquals("ABC CarWash Palokka", wholeEuroMatch.transaction.payeeName)
    }

    @Test
    fun `matches Google Wallet Debit vs Bank Norwegian Visa rules`() {
        val rules = googleWalletRules()

        val debitInput = RuleEvaluationInput(
            packageName = "com.google.android.apps.walletnfcrel",
            appName = "Google Wallet",
            title = "K-Market Äijälä",
            message = "€16.91 with Nordea Debit ••7494",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )
        val debitMatch = NotificationRuleEngine.evaluateRules(debitInput, rules) as RuleMatchResult.Matched
        assertEquals("Google Wallet Debit", debitMatch.rule.name)
        assertEquals(-16910L, debitMatch.transaction.amountMilliunits)
        assertEquals("K-Market Äijälä", debitMatch.transaction.payeeName)
        assertEquals("Nordea Korttitili 65", debitMatch.transaction.ynabAccountName)

        val norwegianInput = RuleEvaluationInput(
            packageName = "com.google.android.apps.walletnfcrel",
            appName = "Google Wallet",
            title = "K-Market Äijälä",
            message = "€4.49 with Bank Norwegian ••5998",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )
        val norwegianMatch = NotificationRuleEngine.evaluateRules(norwegianInput, rules) as RuleMatchResult.Matched
        assertEquals("Google Wallet Norwegian", norwegianMatch.rule.name)
        assertEquals(-4490L, norwegianMatch.transaction.amountMilliunits)
        assertEquals("Norwegian Visa", norwegianMatch.transaction.ynabAccountName)
    }

    @Test
    fun `expense rule with negative captured amount produces positive inflow`() {
        val rule = ParsingRuleEntity(
            id = 20,
            packageName = "com.example.bank",
            name = "Card transaction",
            enabled = true,
            priority = 0,
            messageRegex = """Card charge (?<amount>-?[0-9.,]+) EUR at (?<payee>.+)""",
            direction = TransactionDirection.EXPENSE,
            payeeTemplate = "{{payee}}",
            memoTemplate = "",
            ynabAccountId = "acc-1",
            ynabAccountName = "Checking",
            createdAt = 1L,
            updatedAt = 1L,
        )
        val input = RuleEvaluationInput(
            packageName = "com.example.bank",
            appName = "Bank",
            title = "Card",
            message = "Card charge -14,50 EUR at Refund Store",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )

        val result = NotificationRuleEngine.evaluateRules(input, listOf(rule)) as RuleMatchResult.Matched
        assertEquals(14500L, result.transaction.amountMilliunits)
        assertEquals("Refund Store", result.transaction.payeeName)
        assertEquals("", result.transaction.memo)
    }

    @Test
    fun `inflow rule produces positive milliunits for positive amounts and negative for negative amounts`() {
        val rule = ParsingRuleEntity(
            id = 21,
            packageName = "com.example.bank",
            name = "Incoming transfer",
            enabled = true,
            priority = 0,
            titleRegex = """^Saapuva maksu$""",
            messageRegex = """Sait (?<amount>[+-]?[0-9,]+) EUR lähettäjältä (?<sender>.+)""",
            direction = TransactionDirection.INFLOW,
            payeeTemplate = "{{sender}}",
            memoTemplate = "Transfer at {{time}}",
            ynabAccountId = "acc-1",
            ynabAccountName = "Checking",
            createdAt = 1L,
            updatedAt = 1L,
        )

        val positiveInput = RuleEvaluationInput(
            packageName = "com.example.bank",
            appName = "Bank",
            title = "Saapuva maksu",
            message = "Sait 250,00 EUR lähettäjältä Employer Oy",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )
        val positiveMatch = NotificationRuleEngine.evaluateRules(positiveInput, listOf(rule)) as RuleMatchResult.Matched
        assertEquals(250000L, positiveMatch.transaction.amountMilliunits)
        assertEquals("Employer Oy", positiveMatch.transaction.payeeName)
        assertEquals("Transfer at 15:26", positiveMatch.transaction.memo)

        val negativeInput = positiveInput.copy(message = "Sait -25,00 EUR lähettäjältä Reversal")
        val negativeMatch = NotificationRuleEngine.evaluateRules(negativeInput, listOf(rule)) as RuleMatchResult.Matched
        assertEquals(-25000L, negativeMatch.transaction.amountMilliunits)
    }

    @Test
    fun `returns NoMatch for unmatched notifications or disabled rules`() {
        val unmatched = RuleEvaluationInput(
            packageName = "fi.nordea.mobilebank",
            appName = "Nordea",
            title = "Turvallisuusilmoitus",
            message = "Kirjauduit sisään mobiilipankkiin.",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )
        assertEquals(RuleMatchResult.NoMatch, NotificationRuleEngine.evaluateRules(unmatched, nordeaRules()))

        val disabledRule = nordeaRules().first().copy(enabled = false)
        val matchingInput = unmatched.copy(
            title = "Korttimaksu",
            message = "Maksoit 2,00 EUR saajalle K-Market Äijälä",
        )
        assertEquals(
            RuleMatchResult.NoMatch,
            NotificationRuleEngine.evaluateRules(matchingInput, listOf(disabledRule)),
        )
        assertTrue(
            NotificationRuleEngine.testSingleRule(matchingInput, disabledRule) is RuleMatchResult.Matched,
        )
    }

    @Test
    fun `returns InvalidMatch when title and message capture groups conflict`() {
        val rule = ParsingRuleEntity(
            id = 30,
            packageName = "com.example.bank",
            name = "Conflicting captures",
            enabled = true,
            titleRegex = """Pay (?<payee>.+)""",
            messageRegex = """Paid (?<amount>[0-9.]+) EUR to (?<payee>.+)""",
            payeeTemplate = "{{payee}}",
            memoTemplate = "",
            ynabAccountId = "acc-1",
            ynabAccountName = "Checking",
            createdAt = 1L,
            updatedAt = 1L,
        )
        val input = RuleEvaluationInput(
            packageName = "com.example.bank",
            appName = "Bank",
            title = "Pay Store A",
            message = "Paid 10.00 EUR to Store B",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )

        val result = NotificationRuleEngine.evaluateRules(input, listOf(rule))
        assertTrue(result is RuleMatchResult.InvalidMatch)
        val invalid = result as RuleMatchResult.InvalidMatch
        assertTrue(invalid.reason.contains("Conflicting values"))
    }

    @Test
    fun `effectiveMessage prefers non-blank bigText over text`() {
        val withBigText = NotificationPayload(
            packageName = "fi.nordea.mobilebank",
            appName = "Nordea",
            title = "Korttimaksu",
            text = "Maksoit 8,61 EUR saajalle K-citymarket...",
            bigText = "Maksoit 8,61 EUR saajalle K-citymarket Jyväskylä Palokka",
            postTime = sampleTimestampMillis,
            receivedAt = sampleTimestampMillis,
        )
        assertEquals(
            "Maksoit 8,61 EUR saajalle K-citymarket Jyväskylä Palokka",
            withBigText.effectiveMessage(),
        )

        val withBlankBigText = withBigText.copy(bigText = "   ")
        assertEquals("Maksoit 8,61 EUR saajalle K-citymarket...", withBlankBigText.effectiveMessage())

        val empty = withBigText.copy(text = null, bigText = null)
        assertEquals("", empty.effectiveMessage())
    }

    @Test
    fun `validateRule reports missing fields invalid regex missing amount unknown template vars and missing account`() {
        val brokenRule = ParsingRuleEntity(
            id = 1,
            packageName = "fi.nordea.mobilebank",
            name = "   ",
            enabled = true,
            titleRegex = null,
            messageRegex = null,
            payeeTemplate = "  ",
            memoTemplate = "{{unknownVar}}",
            ynabAccountId = null,
            ynabAccountName = null,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val errors = NotificationRuleEngine.validateRule(brokenRule)
        assertTrue(errors.any { it.contains("Rule name") })
        assertTrue(errors.any { it.contains("title regex or message regex") })
        assertTrue(errors.any { it.contains("Payee template is required") })
        assertTrue(errors.any { it.contains("unknownVar") })
        assertTrue(errors.any { it.contains("YNAB account") })

        val missingAmountRule = brokenRule.copy(
            name = "No amount group",
            enabled = false,
            messageRegex = """Paid to (?<payee>.+)""",
            payeeTemplate = "{{payee}}",
            memoTemplate = "[{{time}}]",
        )
        val missingAmountErrors = NotificationRuleEngine.validateRule(missingAmountRule)
        assertEquals(1, missingAmountErrors.size)
        assertTrue(missingAmountErrors.first().contains("(?<amount>...)"))

        val validDisabledRule = missingAmountRule.copy(
            messageRegex = """Paid (?<amount>[0-9.,]+) to (?<payee>.+)""",
        )
        assertTrue(NotificationRuleEngine.validateRule(validDisabledRule).isEmpty())
    }

    @Test
    fun `buildTemplateVariables includes built-ins and merges regex captures`() {
        val input = RuleEvaluationInput(
            packageName = "fi.nordea.mobilebank",
            appName = "Nordea",
            title = "Card payment",
            message = "Paid 8,61 EUR at Coffee Shop",
            timestampMillis = sampleTimestampMillis,
            zoneId = helsinkiZone,
        )

        val builtInsOnly = NotificationRuleEngine.buildTemplateVariables(input)
        assertEquals(
            mapOf(
                "app" to "Nordea",
                "title" to "Card payment",
                "message" to "Paid 8,61 EUR at Coffee Shop",
                "time" to "15:26",
            ),
            builtInsOnly,
        )

        val withCaptures = NotificationRuleEngine.buildTemplateVariables(
            input = input,
            captures = linkedMapOf(
                "amount" to "8,61",
                "payee" to "Coffee Shop",
                "title" to "Overridden",
            ),
        )
        assertEquals("8,61", withCaptures["amount"])
        assertEquals("Coffee Shop", withCaptures["payee"])
        assertEquals("Overridden", withCaptures["title"])
        assertEquals("15:26", withCaptures["time"])
    }
}
