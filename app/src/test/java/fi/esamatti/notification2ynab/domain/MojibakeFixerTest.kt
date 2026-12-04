package fi.esamatti.notification2ynab.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MojibakeFixerTest {

    private fun latin1Mojibake(s: String) = String(s.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
    private fun cp1252Mojibake(s: String) =
        String(s.toByteArray(Charsets.UTF_8), charset("windows-1252"))

    @Test
    fun repairsLatin1Mojibake() {
        assertEquals("K-Market Äijälä", MojibakeFixer.fix(latin1Mojibake("K-Market Äijälä")))
    }

    @Test
    fun repairsCp1252Mojibake() {
        assertEquals("K-Market Äijälä Öö Åå €", MojibakeFixer.fix(cp1252Mojibake("K-Market Äijälä Öö Åå €")))
    }

    @Test
    fun leavesCorrectTextUntouched() {
        listOf("K-Market Äijälä", "Maksoit 2,35 EUR", "€2.35 with Nordea ••1253", "Ã ok", "").forEach {
            assertEquals(it, MojibakeFixer.fix(it))
        }
    }

    @Test
    fun handlesNull() {
        assertNull(MojibakeFixer.fix(null))
    }
}
