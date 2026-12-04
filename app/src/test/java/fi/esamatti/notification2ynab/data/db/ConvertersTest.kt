package fi.esamatti.notification2ynab.data.db

import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConvertersTest {
    private val converters = Converters()

    @Test
    fun notificationStatusRoundTrip() {
        for (status in NotificationStatus.entries) {
            val encoded = converters.fromNotificationStatus(status)
            assertEquals(status, converters.toNotificationStatus(encoded))
        }
    }

    @Test
    fun unknownNotificationStatusFallsBackToUnmatched() {
        assertEquals(NotificationStatus.UNMATCHED, converters.toNotificationStatus("UNKNOWN_STATUS"))
    }

    @Test
    fun transactionDirectionRoundTrip() {
        for (direction in TransactionDirection.entries) {
            val encoded = converters.fromTransactionDirection(direction)
            assertEquals(direction, converters.toTransactionDirection(encoded))
        }
    }

    @Test
    fun unknownTransactionDirectionFallsBackToExpense() {
        assertEquals(TransactionDirection.EXPENSE, converters.toTransactionDirection("UNKNOWN"))
    }

    @Test
    fun ynabFlagColorRoundTrip() {
        for (color in YnabFlagColor.entries) {
            val encoded = converters.fromYnabFlagColor(color)
            assertEquals(color.apiValue, encoded)
            assertEquals(color, converters.toYnabFlagColor(encoded))
        }
    }

    @Test
    fun ynabFlagColorHandlesNullAndCaseInsensitiveValues() {
        assertNull(converters.fromYnabFlagColor(null))
        assertNull(converters.toYnabFlagColor(null))
        assertNull(converters.toYnabFlagColor(""))
        assertNull(converters.toYnabFlagColor("magenta"))
        assertEquals(YnabFlagColor.BLUE, converters.toYnabFlagColor("BLUE"))
        assertEquals(YnabFlagColor.GREEN, converters.toYnabFlagColor("  Green "))
    }
}
