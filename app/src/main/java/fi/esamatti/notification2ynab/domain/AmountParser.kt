package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.model.TransactionDirection
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Parses localized numeric amount strings into YNAB milliunits using [BigDecimal] to avoid
 * floating-point rounding errors, and formats milliunits for UI display.
 *
 * Sign semantics:
 * - [TransactionDirection.EXPENSE] negates the parsed value, so a positive amount (e.g. `"6.70"`)
 *   becomes an outflow (`-6700L`) and a negative amount (e.g. `"-6.70"`, such as a refund) becomes
 *   an inflow (`+6700L`).
 * - [TransactionDirection.INFLOW] preserves the parsed sign, so `"6.70"` becomes `+6700L` and
 *   `"-6.70"` becomes `-6700L`.
 */
object AmountParser {
    private val MILLIUNITS_FACTOR = BigDecimal(1000)

    /**
     * Parses [rawAmount] and converts it to signed YNAB milliunits according to [direction].
     *
     * Supports decimal commas (`"2,00"`), decimal dots (`"6.70"`), space/NBSP/comma/dot thousands
     * separators (`"1 234,56"`, `"1,234.56"`, `"1.234,56"`), and optional leading `+` or `-`
     * (including Unicode minus `−`). Returns `null` if [rawAmount] cannot be parsed cleanly or
     * overflows [Long].
     */
    fun toYnabMilliunits(rawAmount: String, direction: TransactionDirection): Long? {
        val decimal = parseDecimal(rawAmount) ?: return null
        val signedMilliunits = try {
            decimal
                .multiply(MILLIUNITS_FACTOR)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        } catch (_: ArithmeticException) {
            return null
        }

        return when (direction) {
            TransactionDirection.EXPENSE -> {
                if (signedMilliunits == Long.MIN_VALUE) return null
                -signedMilliunits
            }
            TransactionDirection.INFLOW -> signedMilliunits
        }
    }

    /**
     * Formats YNAB [milliunits] for human-readable UI display with an explicit sign for non-zero
     * values (e.g. `-6700L` -> `"-6.70"`, `12500L` -> `"+12.50"`, `0L` -> `"0.00"`).
     *
     * Uses two decimal places when the third decimal digit is zero, and three decimal places
     * otherwise so sub-cent precision is never silently dropped.
     */
    fun formatMilliunits(milliunits: Long): String {
        if (milliunits == 0L) return "0.00"
        val sign = if (milliunits < 0L) "-" else "+"
        val absDecimal = BigDecimal.valueOf(milliunits, 3).abs()
        val scale = if (milliunits % 10L == 0L) 2 else 3
        return sign + absDecimal.setScale(scale, RoundingMode.UNNECESSARY).toPlainString()
    }

    /**
     * Normalizes a localized numeric string into a [BigDecimal], or returns `null` if malformed.
     */
    internal fun parseDecimal(rawAmount: String): BigDecimal? {
        val trimmed = rawAmount.trim()
        if (trimmed.isEmpty()) return null

        var index = 0
        val sign = when (trimmed[0]) {
            '-', '\u2212' -> {
                index = 1
                "-"
            }
            '+' -> {
                index = 1
                ""
            }
            else -> ""
        }

        // Strip spaces, NBSP, and narrow no-break spaces commonly used as thousands separators.
        val body = trimmed.substring(index)
            .replace(" ", "")
            .replace("\u00A0", "")
            .replace("\u202F", "")

        if (body.isEmpty()) return null
        if (!body.all { it.isDigit() || it == '.' || it == ',' }) return null

        val normalized = normalizeSeparators(body) ?: return null
        return try {
            BigDecimal(sign + normalized)
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun normalizeSeparators(body: String): String? {
        val hasDot = '.' in body
        val hasComma = ',' in body

        return when {
            !hasDot && !hasComma -> body

            hasDot && hasComma -> {
                val lastDot = body.lastIndexOf('.')
                val lastComma = body.lastIndexOf(',')
                if (lastDot > lastComma) {
                    // Format like 1,234.56
                    val integerPart = body.substring(0, lastDot)
                    val fractionPart = body.substring(lastDot + 1)
                    if ('.' in integerPart || !isValidThousandsSeparated(integerPart, ',')) {
                        return null
                    }
                    if (fractionPart.isEmpty() || !fractionPart.all { it.isDigit() }) {
                        return null
                    }
                    integerPart.replace(",", "") + "." + fractionPart
                } else {
                    // Format like 1.234,56
                    val integerPart = body.substring(0, lastComma)
                    val fractionPart = body.substring(lastComma + 1)
                    if (',' in integerPart || !isValidThousandsSeparated(integerPart, '.')) {
                        return null
                    }
                    if (fractionPart.isEmpty() || !fractionPart.all { it.isDigit() }) {
                        return null
                    }
                    integerPart.replace(".", "") + "." + fractionPart
                }
            }

            hasComma -> {
                val parts = body.split(',')
                when {
                    parts.any { it.isEmpty() } -> null
                    parts.size == 2 -> {
                        val (intPart, fracPart) = parts
                        if (intPart != "0" && intPart.length in 1..3 && fracPart.length == 3) {
                            // Likely US-style thousands separator without decimals (e.g. "1,250")
                            intPart + fracPart
                        } else {
                            "$intPart.$fracPart"
                        }
                    }
                    else -> {
                        // Multiple commas must be valid thousands grouping (e.g. "1,234,567")
                        if (!isValidThousandsSeparated(body, ',')) null else body.replace(",", "")
                    }
                }
            }

            else -> {
                // Only dots present
                val parts = body.split('.')
                when {
                    parts.any { it.isEmpty() } -> null
                    parts.size == 2 -> body
                    else -> {
                        // Multiple dots must be valid thousands grouping (e.g. "1.234.567")
                        if (!isValidThousandsSeparated(body, '.')) null else body.replace(".", "")
                    }
                }
            }
        }
    }

    private fun isValidThousandsSeparated(value: String, separator: Char): Boolean {
        val parts = value.split(separator)
        if (parts.size < 2) return false
        val first = parts.first()
        if (first.isEmpty() || first.length > 3 || !first.all { it.isDigit() }) return false
        for (i in 1 until parts.size) {
            val part = parts[i]
            if (part.length != 3 || !part.all { it.isDigit() }) return false
        }
        return true
    }
}
