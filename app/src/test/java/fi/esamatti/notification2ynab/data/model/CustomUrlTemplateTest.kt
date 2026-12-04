package fi.esamatti.notification2ynab.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomUrlTemplateTest {
    @Test
    fun substitutesAllPlaceholders() {
        val rendered = renderCustomTransactionUrl(
            template = "https://example.com/plans/{plan_id}/accounts/{account_id}/tx/{transaction_id}",
            transactionId = "tx-123",
            accountId = "acc-456",
            planId = "plan-789",
        )
        assertEquals("https://example.com/plans/plan-789/accounts/acc-456/tx/tx-123", rendered)
    }

    @Test
    fun substitutesTransactionIdOnlyTemplate() {
        val rendered = renderCustomTransactionUrl(
            template = "https://budget.example.org/transactions/{transaction_id}",
            transactionId = "uuid-abc-123",
        )
        assertEquals("https://budget.example.org/transactions/uuid-abc-123", rendered)
    }

    @Test
    fun rejectsBlankTemplateOrTransactionId() {
        assertNull(renderCustomTransactionUrl("", "tx-123"))
        assertNull(renderCustomTransactionUrl("   ", "tx-123"))
        assertNull(renderCustomTransactionUrl("https://example.com/{transaction_id}", ""))
        assertNull(renderCustomTransactionUrl("https://example.com/{transaction_id}", "   "))
    }

    @Test
    fun rejectsNonHttpSchemesAndInvalidUrls() {
        assertNull(renderCustomTransactionUrl("javascript:alert('{transaction_id}')", "tx-123"))
        assertNull(renderCustomTransactionUrl("file:///etc/{transaction_id}", "tx-123"))
        assertNull(renderCustomTransactionUrl("not-a-url/{transaction_id}", "tx-123"))
        assertNull(renderCustomTransactionUrl("https:///missing-host/{transaction_id}", "tx-123"))
    }

    @Test
    fun allowsHttpSchemeAndQueryParameters() {
        val rendered = renderCustomTransactionUrl(
            template = "http://localhost:8080/tx?id={transaction_id}&account={account_id}",
            transactionId = "tx-1",
            accountId = "acc-2",
        )
        assertEquals("http://localhost:8080/tx?id=tx-1&account=acc-2", rendered)
    }

    @Test
    fun encodesSpecialCharactersInPlaceholders() {
        val rendered = renderCustomTransactionUrl(
            template = "https://example.com/tx/{transaction_id}",
            transactionId = "tx 1/2",
        )
        assertEquals("https://example.com/tx/tx%201%2F2", rendered)
    }
}
