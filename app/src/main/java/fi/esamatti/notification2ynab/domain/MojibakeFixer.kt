package fi.esamatti.notification2ynab.domain

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Repairs "mojibake" in notification text: UTF-8 bytes that the posting app wrongly decoded as
 * ISO-8859-1 or Windows-1252 (e.g. `Äijälä` shown as `Ã„ijÃ¤lÃ¤` / `Ã\u0084ijÃ¤lÃ¤`).
 *
 * Detection is conservative: the text is re-encoded to single bytes and strictly decoded as UTF-8.
 * The repaired text is returned only when every character maps to a byte, the bytes form valid
 * UTF-8, and at least one multi-byte sequence was present. Correct text such as `Äijälä` is left
 * untouched because a lone `Ä`/`ä` byte is never followed by a UTF-8 continuation byte.
 */
object MojibakeFixer {

    /** Windows-1252 characters in the 0x80–0x9F range mapped back to their byte values. */
    private val cp1252Reverse: Map<Char, Int> = mapOf(
        '€' to 0x80, '‚' to 0x82, 'ƒ' to 0x83, '„' to 0x84,
        '…' to 0x85, '†' to 0x86, '‡' to 0x87, 'ˆ' to 0x88,
        '‰' to 0x89, 'Š' to 0x8A, '‹' to 0x8B, 'Œ' to 0x8C,
        'Ž' to 0x8E, '‘' to 0x91, '’' to 0x92, '“' to 0x93,
        '”' to 0x94, '•' to 0x95, '–' to 0x96, '—' to 0x97,
        '˜' to 0x98, '™' to 0x99, 'š' to 0x9A, '›' to 0x9B,
        'œ' to 0x9C, 'ž' to 0x9E, 'Ÿ' to 0x9F,
    )

    /** Returns [text] with mojibake repaired, or unchanged when it does not look like mojibake. */
    fun fix(text: String?): String? {
        if (text == null) return null
        // UTF-8 multi-byte sequences start with lead bytes 0xC2..0xF4.
        if (text.none { it in 'Â'..'ô' }) return text

        val bytes = ByteArray(text.length)
        for ((index, char) in text.withIndex()) {
            val byte = when {
                char.code <= 0xFF -> char.code
                else -> cp1252Reverse[char] ?: return text
            }
            bytes[index] = byte.toByte()
        }

        val decoded = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            return text
        }
        return if (decoded.length < text.length) decoded else text
    }
}
