package fi.esamatti.notification2ynab.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRegexTest {
    @Test
    fun `extracts named capture groups while ignoring escapes character classes and lookbehinds`() {
        val pattern = """(?<=EUR )(?<amount>[0-9,]+) [(?<ignored>a-z)] \((?<note>[^)]+)\) \Q(?<quoted>x)\E (?<!foo)(?<payee>.+)"""
        assertEquals(
            listOf("amount", "note", "payee"),
            NotificationRegex.extractNamedGroupNames(pattern),
        )
    }

    @Test
    fun `rejects underscores in named capture groups with clear error message`() {
        val error = NotificationRegex.validate("""Maksoit (?<raw_amount>[0-9,]+) EUR""")
        assertNotNull(error)
        assertTrue(error!!.contains("raw_amount"))
        assertTrue(error.contains("underscores"))
    }

    @Test
    fun `rejects invalid regex syntax and duplicate group names`() {
        assertNotNull(NotificationRegex.validate("""(?<amount>[0-9"""))
        val dupError = NotificationRegex.validate("""(?<amount>\d+) and (?<amount>\d+)""")
        assertNotNull(dupError)
        assertTrue(dupError!!.contains("Duplicate"))
    }

    @Test
    fun `skips group names that appear only inside a comments-mode comment`() {
        val compiled = NotificationRegex.compile("""(?x)(?<amount>[0-9]+) # (?<unused>x)""")
        val captures = NotificationRegex.findCaptures(compiled, "123")
        assertEquals(mapOf("amount" to "123"), captures)
    }

    @Test
    fun `supports unicode case-insensitive matching`() {
        val compiled = NotificationRegex.compile("""(?<payee>äijälä) (?<amount>[0-9,]+)""", ignoreCase = true)
        val captures = NotificationRegex.findCaptures(compiled, "K-Market ÄIJÄLÄ 2,00 EUR")
        assertNotNull(captures)
        assertEquals("ÄIJÄLÄ", captures!!["payee"])
        assertEquals("2,00", captures["amount"])

        val caseSensitive = NotificationRegex.compile("""(?<payee>äijälä) (?<amount>[0-9,]+)""", ignoreCase = false)
        assertNull(NotificationRegex.findCaptures(caseSensitive, "K-Market ÄIJÄLÄ 2,00 EUR"))
    }
}
