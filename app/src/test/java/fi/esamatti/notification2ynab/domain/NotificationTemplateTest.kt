package fi.esamatti.notification2ynab.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTemplateTest {
    @Test
    fun `lists distinct variables in order including whitespace inside braces`() {
        val vars = NotificationTemplate.listTemplateVariables(
            "[{{ time }}] {{payee}} ({{ amount }}) - {{payee}}",
        )
        assertEquals(listOf("time", "payee", "amount"), vars)
    }

    @Test
    fun `validates valid templates against built-ins and custom capture groups`() {
        val available = NotificationTemplate.BUILT_IN_VARIABLES + setOf("payee", "card")
        val errors = NotificationTemplate.validateTemplate(
            "[{{time}}] {{ payee }} ({{card}}) via {{app}}",
            available,
        )
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `detects unclosed opening braces and unmatched closing braces`() {
        val unclosed = NotificationTemplate.validateTemplate("Hello {{payee", setOf("payee"))
        assertTrue(unclosed.any { it.contains("Unclosed '{{'") })

        val unmatchedClose = NotificationTemplate.validateTemplate("Hello payee}}", setOf("payee"))
        assertTrue(unmatchedClose.any { it.contains("Unmatched closing '}}'") })

        val nestedOpen = NotificationTemplate.validateTemplate("{{foo {{bar}}", setOf("foo", "bar"))
        assertTrue(nestedOpen.any { it.contains("Unclosed '{{'") })
    }

    @Test
    fun `detects empty and unknown template variables`() {
        val empty = NotificationTemplate.validateTemplate("{{   }}", NotificationTemplate.BUILT_IN_VARIABLES)
        assertTrue(empty.any { it.contains("Empty template variable") })

        val unknown = NotificationTemplate.validateTemplate(
            "{{payee}} {{unknownVar}}",
            NotificationTemplate.BUILT_IN_VARIABLES + "payee",
        )
        assertEquals(1, unknown.size)
        assertTrue(unknown.first().contains("unknownVar"))
    }

    @Test
    fun `renders template with values and reports missing variables`() {
        val complete = NotificationTemplate.renderTemplate(
            "[{{ time }}] {{ payee }}",
            mapOf("time" to "14:25", "payee" to "K-Market Äijälä"),
        )
        assertTrue(complete.isComplete)
        assertEquals("[14:25] K-Market Äijälä", complete.rendered)

        val partial = NotificationTemplate.renderTemplate(
            "{{payee}} ({{note}})",
            mapOf("payee" to "Prisma"),
        )
        assertFalse(partial.isComplete)
        assertEquals(listOf("note"), partial.missingVariables)
        assertEquals("Prisma ()", partial.rendered)
    }
}
