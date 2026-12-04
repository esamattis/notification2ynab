package fi.esamatti.notification2ynab.ui.rules

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.domain.AmountParser
import fi.esamatti.notification2ynab.domain.NotificationRegex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuleEditorDefaultsTest {

    @Test
    fun `new rule draft uses bracketed time and title as default memo template`() {
        val draft = RuleDraft()
        assertEquals("[{{time}}] {{title}}", draft.memoTemplate)
        assertEquals(RuleDraft.DEFAULT_MEMO_TEMPLATE, draft.memoTemplate)
    }

    @Test
    fun `capture group quick-insert snippets extract grouped and signed amounts cleanly`() {
        assertNull(NotificationRegex.validate(AMOUNT_CAPTURE_GROUP_SNIPPET))
        assertNull(NotificationRegex.validate(PAYEE_CAPTURE_GROUP_SNIPPET))

        assertEquals(listOf("amount"), NotificationRegex.extractNamedGroupNames(AMOUNT_CAPTURE_GROUP_SNIPPET))
        assertEquals(listOf("payee"), NotificationRegex.extractNamedGroupNames(PAYEE_CAPTURE_GROUP_SNIPPET))

        val combined = NotificationRegex.compile("$AMOUNT_CAPTURE_GROUP_SNIPPET EUR at $PAYEE_CAPTURE_GROUP_SNIPPET")

        val cases = listOf(
            "Paid 12,50 EUR at Coffee Shop" to (-12_500L to "Coffee Shop"),
            "Refund −4.99 EUR at Bakery" to (4_990L to "Bakery"),
            "Refund −\u00A04.99 EUR at Bakery" to (4_990L to "Bakery"),
            "Paid 1.234,56 EUR at Furniture Store" to (-1_234_560L to "Furniture Store"),
            "Paid 1,234.56 EUR at Airline" to (-1_234_560L to "Airline"),
            "Paid 1 234,56 EUR at Electronics" to (-1_234_560L to "Electronics"),
            "Paid 1\u00A0234,56 EUR at Groceries" to (-1_234_560L to "Groceries"),
        )

        for ((message, expected) in cases) {
            val captures = NotificationRegex.findCaptures(combined, message)
            val rawAmount = captures?.get("amount")
            val milliunits = rawAmount?.let {
                AmountParser.toYnabMilliunits(it, TransactionDirection.EXPENSE)
            }
            assertEquals("Failed amount for: $message (raw=$rawAmount)", expected.first, milliunits)
            assertEquals("Failed payee for: $message", expected.second, captures?.get("payee"))
        }
    }

    @Test
    fun `insertAtSelection replaces selected text or inserts at cursor position`() {
        val anchored = TextFieldValue(
            text = "^Paid 12,50 EUR$",
            selection = TextRange(start = 6, end = 11),
        )
        val replaced = insertAtSelection(anchored, AMOUNT_CAPTURE_GROUP_SNIPPET)
        assertEquals("^Paid $AMOUNT_CAPTURE_GROUP_SNIPPET EUR$", replaced.text)
        assertEquals(TextRange(6 + AMOUNT_CAPTURE_GROUP_SNIPPET.length), replaced.selection)

        val atCursor = TextFieldValue(
            text = "^Paid  EUR$",
            selection = TextRange(6),
        )
        val inserted = insertAtSelection(atCursor, PAYEE_CAPTURE_GROUP_SNIPPET)
        assertEquals("^Paid $PAYEE_CAPTURE_GROUP_SNIPPET EUR$", inserted.text)
        assertEquals(TextRange(6 + PAYEE_CAPTURE_GROUP_SNIPPET.length), inserted.selection)
    }
}
