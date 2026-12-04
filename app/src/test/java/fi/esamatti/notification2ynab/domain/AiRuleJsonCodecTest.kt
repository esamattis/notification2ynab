package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRuleJsonCodecTest {

    @Test
    fun `decodes full minimal rule json object`() {
        val raw = """
            {
              "packageName": "com.example.bank",
              "name": "Card payment",
              "titleRegex": "^Payment$",
              "messageRegex": "Paid (?<amount>\\d+[.,]\\d{2}) € at (?<payee>.+)",
              "ignoreCase": false,
              "direction": "INFLOW",
              "payeeTemplate": "{{payee}}",
              "memoTemplate": "[{{time}}] {{title}}",
              "ynabAccountName": "Nordea Debit",
              "ynabFlagColor": "blue",
              "dismissAfterImport": true
            }
        """.trimIndent()

        val result = AiRuleJsonCodec.decode(raw)
        assertTrue(result is AiRuleParseResult.Success)
        val rule = (result as AiRuleParseResult.Success).rule
        assertEquals("com.example.bank", rule.packageName)
        assertEquals("Card payment", rule.name)
        assertEquals("^Payment$", rule.titleRegex)
        assertEquals("""Paid (?<amount>\d+[.,]\d{2}) € at (?<payee>.+)""", rule.messageRegex)
        assertFalse(rule.ignoreCase)
        assertEquals(TransactionDirection.INFLOW, rule.direction)
        assertEquals("{{payee}}", rule.payeeTemplate)
        assertEquals("[{{time}}] {{title}}", rule.memoTemplate)
        assertEquals("Nordea Debit", rule.ynabAccountName)
        assertEquals(YnabFlagColor.BLUE, rule.ynabFlagColor)
        assertTrue(rule.dismissAfterImport)
    }

    @Test
    fun `strips markdown json code fence and surrounding text`() {
        val raw = """
            Here is your rule:
            ```json
            {
              "packageName": "com.example.wallet",
              "name": "Wallet tap",
              "messageRegex": "(?<amount>\\d+\\.\\d{2})",
              "direction": "expense",
              "payeeTemplate": "{{title}}",
              "memoTemplate": "",
              "ynabFlagColor": "GREEN"
            }
            ```
        """.trimIndent()

        val result = AiRuleJsonCodec.decode(raw)
        assertTrue(result is AiRuleParseResult.Success)
        val rule = (result as AiRuleParseResult.Success).rule
        assertEquals("com.example.wallet", rule.packageName)
        assertEquals("Wallet tap", rule.name)
        assertEquals(TransactionDirection.EXPENSE, rule.direction)
        assertEquals("", rule.memoTemplate)
        assertEquals(YnabFlagColor.GREEN, rule.ynabFlagColor)
        assertTrue(rule.ignoreCase)
        assertFalse(rule.dismissAfterImport)
    }

    @Test
    fun `strips markdown json code fence even when json string contains triple backticks`() {
        val raw = """
            ```json
            {
              "name": "Receipt",
              "messageRegex": "(?<amount>\\d+\\.\\d{2})",
              "memoTemplate": "Receipt ```"
            }
            ```
        """.trimIndent()

        val result = AiRuleJsonCodec.decode(raw)
        assertTrue(result is AiRuleParseResult.Success)
        val rule = (result as AiRuleParseResult.Success).rule
        assertEquals("Receipt", rule.name)
        assertEquals("Receipt ```", rule.memoTemplate)
    }

    @Test
    fun `ignores unknown keys and treats none flag color as null`() {
        val raw = """
            {
              "name": "Refund",
              "messageRegex": "Refund (?<amount>\\d+\\.\\d{2})",
              "unknownExtraField": 123,
              "ynabFlagColor": "none"
            }
        """.trimIndent()

        val result = AiRuleJsonCodec.decode(raw)
        assertTrue(result is AiRuleParseResult.Success)
        val rule = (result as AiRuleParseResult.Success).rule
        assertEquals("Refund", rule.name)
        assertNull(rule.packageName)
        assertNull(rule.memoTemplate)
        assertNull(rule.ynabFlagColor)
    }

    @Test
    fun `rejects json arrays and multiple fenced code blocks`() {
        val singleArray = """[{"name": "Rule 1", "messageRegex": "(?<amount>\\d+)"}]"""
        val singleArrayResult = AiRuleJsonCodec.decode(singleArray)
        assertTrue(singleArrayResult is AiRuleParseResult.Error)
        assertTrue((singleArrayResult as AiRuleParseResult.Error).message.contains("one rule", ignoreCase = true))

        val multiArray = """
            [
              {"name": "Rule 1", "messageRegex": "(?<amount>\\d+)"},
              {"name": "Rule 2", "messageRegex": "(?<amount>\\d+)"}
            ]
        """.trimIndent()
        val arrayResult = AiRuleJsonCodec.decode(multiArray)
        assertTrue(arrayResult is AiRuleParseResult.Error)
        assertTrue((arrayResult as AiRuleParseResult.Error).message.contains("one rule", ignoreCase = true))

        val multiFence = """
            ```json
            {"name": "Rule 1"}
            ```
            ```json
            {"name": "Rule 2"}
            ```
        """.trimIndent()
        val fenceResult = AiRuleJsonCodec.decode(multiFence)
        assertTrue(fenceResult is AiRuleParseResult.Error)
        assertTrue((fenceResult as AiRuleParseResult.Error).message.contains("one rule", ignoreCase = true))
    }

    @Test
    fun `rejects invalid json, unrecognized objects, and invalid enums`() {
        assertTrue(AiRuleJsonCodec.decode("   ") is AiRuleParseResult.Error)
        assertTrue(AiRuleJsonCodec.decode("not json") is AiRuleParseResult.Error)
        assertTrue(AiRuleJsonCodec.decode("{}") is AiRuleParseResult.Error)
        assertTrue(AiRuleJsonCodec.decode("""{"foo":"bar"}""") is AiRuleParseResult.Error)

        val badDirection = AiRuleJsonCodec.decode("""{"name":"Test","direction":"TRANSFER"}""")
        assertTrue(badDirection is AiRuleParseResult.Error)
        assertTrue((badDirection as AiRuleParseResult.Error).message.contains("direction"))

        val badFlag = AiRuleJsonCodec.decode("""{"name":"Test","ynabFlagColor":"pink"}""")
        assertTrue(badFlag is AiRuleParseResult.Error)
        assertTrue((badFlag as AiRuleParseResult.Error).message.contains("ynabFlagColor"))
    }
}
