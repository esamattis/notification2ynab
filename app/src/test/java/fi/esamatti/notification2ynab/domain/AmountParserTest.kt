package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.model.TransactionDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountParserTest {
    @Test
    fun `expense positive amounts become negative milliunits`() {
        assertEquals(-6700L, AmountParser.toYnabMilliunits("6.70", TransactionDirection.EXPENSE))
        assertEquals(-2000L, AmountParser.toYnabMilliunits("2,00", TransactionDirection.EXPENSE))
        assertEquals(-65000L, AmountParser.toYnabMilliunits("65", TransactionDirection.EXPENSE))
        assertEquals(-10L, AmountParser.toYnabMilliunits("0,01", TransactionDirection.EXPENSE))
        assertEquals(-12340L, AmountParser.toYnabMilliunits("+12.34", TransactionDirection.EXPENSE))
    }

    @Test
    fun `expense negative amounts become positive inflow milliunits`() {
        assertEquals(6700L, AmountParser.toYnabMilliunits("-6.70", TransactionDirection.EXPENSE))
        assertEquals(5500L, AmountParser.toYnabMilliunits("-5,50", TransactionDirection.EXPENSE))
        // Unicode minus sign (U+2212)
        assertEquals(5500L, AmountParser.toYnabMilliunits("\u22125,50", TransactionDirection.EXPENSE))
    }

    @Test
    fun `inflow preserves sign of parsed amount`() {
        assertEquals(6700L, AmountParser.toYnabMilliunits("6.70", TransactionDirection.INFLOW))
        assertEquals(12340L, AmountParser.toYnabMilliunits("+12.34", TransactionDirection.INFLOW))
        assertEquals(-6700L, AmountParser.toYnabMilliunits("-6.70", TransactionDirection.INFLOW))
        assertEquals(-5500L, AmountParser.toYnabMilliunits("-5,50", TransactionDirection.INFLOW))
    }

    @Test
    fun `parses thousands separators with spaces commas and dots`() {
        assertEquals(-1234560L, AmountParser.toYnabMilliunits("1 234,56", TransactionDirection.EXPENSE))
        assertEquals(-1234560L, AmountParser.toYnabMilliunits("1\u00A0234,56", TransactionDirection.EXPENSE))
        assertEquals(-1234560L, AmountParser.toYnabMilliunits("1,234.56", TransactionDirection.EXPENSE))
        assertEquals(-1234560L, AmountParser.toYnabMilliunits("1.234,56", TransactionDirection.EXPENSE))
        assertEquals(-1234567000L, AmountParser.toYnabMilliunits("1,234,567", TransactionDirection.EXPENSE))
        assertEquals(-1234567000L, AmountParser.toYnabMilliunits("1.234.567", TransactionDirection.EXPENSE))
        assertEquals(-1250000L, AmountParser.toYnabMilliunits("1,250", TransactionDirection.EXPENSE))
        assertEquals(-125L, AmountParser.toYnabMilliunits("0,125", TransactionDirection.EXPENSE))
    }

    @Test
    fun `rounds sub-milliunit decimals using HALF_UP without floating point drift`() {
        assertEquals(-19990L, AmountParser.toYnabMilliunits("19.99", TransactionDirection.EXPENSE))
        assertEquals(-1235L, AmountParser.toYnabMilliunits("1.2345", TransactionDirection.EXPENSE))
        assertEquals(-1234L, AmountParser.toYnabMilliunits("1.2344", TransactionDirection.EXPENSE))
        assertEquals(0L, AmountParser.toYnabMilliunits("0,00", TransactionDirection.EXPENSE))
    }

    @Test
    fun `returns null for malformed strings`() {
        assertNull(AmountParser.toYnabMilliunits("", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits("   ", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits("EUR 6.70", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits("abc", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits("--5.00", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits("1,23.45", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits("1.23,45", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits("12.", TransactionDirection.EXPENSE))
        assertNull(AmountParser.toYnabMilliunits(",50", TransactionDirection.EXPENSE))
    }

    @Test
    fun `formats milliunits for UI display`() {
        assertEquals("-6.70", AmountParser.formatMilliunits(-6700L))
        assertEquals("+12.50", AmountParser.formatMilliunits(12500L))
        assertEquals("0.00", AmountParser.formatMilliunits(0L))
        assertEquals("-0.01", AmountParser.formatMilliunits(-10L))
        assertEquals("-6.755", AmountParser.formatMilliunits(-6755L))
        assertEquals("+1.234", AmountParser.formatMilliunits(1234L))
    }
}
