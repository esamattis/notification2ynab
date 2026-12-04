package fi.esamatti.notification2ynab.domain

import java.util.regex.Matcher
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * A compiled regular expression together with the named capture groups discovered in its pattern.
 */
data class CompiledRegex(
    val pattern: Pattern,
    val groupNames: List<String>,
)

/**
 * Utilities for validating Java/Android regular expressions, discovering named capture groups
 * (`(?<name>...)`), and extracting named captures from matches.
 *
 * Java's [Pattern] (including Android API 26+) restricts named capture group names to
 * `[a-zA-Z][a-zA-Z0-9]*` (underscores are not allowed). This helper validates group names
 * explicitly so users receive clear error messages rather than opaque `PatternSyntaxException`s.
 */
object NotificationRegex {
    private val validGroupNamePattern = Regex("^[a-zA-Z][a-zA-Z0-9]*$")

    /**
     * Extracts all distinct named capture group names (`(?<name>...)`) from [pattern] in order of
     * appearance, ignoring escaped characters, `\Q...\E` quoted literals, character classes
     * `[...]`, and lookbehinds (`(?<=...)`, `(?<!...)`).
     */
    fun extractNamedGroupNames(pattern: String): List<String> {
        val names = LinkedHashSet<String>()
        scanNamedGroups(pattern) { name ->
            if (validGroupNamePattern.matches(name)) {
                names.add(name)
            }
        }
        return names.toList()
    }

    /**
     * Validates [pattern] and returns a human-readable error message if invalid, or `null` if valid.
     *
     * Checks both named capture group naming rules (including disallowing underscores) and
     * [Pattern.compile] syntax with `CASE_INSENSITIVE | UNICODE_CASE` when [ignoreCase] is `true`.
     */
    fun validate(pattern: String, ignoreCase: Boolean = true): String? {
        val seen = mutableSetOf<String>()
        var groupError: String? = null

        scanNamedGroups(pattern) { name ->
            if (groupError != null) return@scanNamedGroups
            when {
                name.isEmpty() -> {
                    groupError = "Named capture group cannot have an empty name '(?<>...)'."
                }
                !validGroupNamePattern.matches(name) -> {
                    groupError =
                        "Invalid named capture group '$name': names must start with a letter and " +
                            "contain only ASCII letters and digits (underscores are not supported)."
                }
                !seen.add(name) -> {
                    groupError = "Duplicate named capture group '$name' in the same pattern."
                }
            }
        }
        if (groupError != null) return groupError

        return try {
            Pattern.compile(pattern, compileFlags(ignoreCase))
            null
        } catch (e: PatternSyntaxException) {
            e.description ?: e.message ?: "Invalid regular expression."
        }
    }

    /**
     * Compiles [pattern] into a [CompiledRegex].
     *
     * @throws IllegalArgumentException if [pattern] fails validation or fails to compile.
     */
    fun compile(pattern: String, ignoreCase: Boolean = true): CompiledRegex {
        val error = validate(pattern, ignoreCase)
        require(error == null) { error ?: "Invalid regular expression." }
        val compiled = Pattern.compile(pattern, compileFlags(ignoreCase))
        val groupNames = extractNamedGroupNames(pattern)
        return CompiledRegex(pattern = compiled, groupNames = groupNames)
    }

    /**
     * Extracts all non-null named capture values for [groupNames] from a [matcher] that has
     * already matched. Names the pattern does not define (e.g. a `(?<name>...)` found by the
     * scanner inside an `(?x)` comment) are skipped instead of throwing.
     */
    fun extractCaptures(matcher: Matcher, groupNames: Collection<String>): Map<String, String> {
        if (groupNames.isEmpty()) return emptyMap()
        val captures = LinkedHashMap<String, String>(groupNames.size)
        for (name in groupNames) {
            val value = try {
                matcher.group(name)
            } catch (_: IllegalArgumentException) {
                null
            }
            if (value != null) {
                captures[name] = value
            }
        }
        return captures
    }

    /**
     * Runs [Matcher.find] for [compiled] against [input] and returns the extracted named captures,
     * or `null` if the pattern does not match.
     */
    fun findCaptures(compiled: CompiledRegex, input: CharSequence): Map<String, String>? {
        val matcher = compiled.pattern.matcher(input)
        if (!matcher.find()) return null
        return extractCaptures(matcher, compiled.groupNames)
    }

    private fun compileFlags(ignoreCase: Boolean): Int =
        if (ignoreCase) {
            Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        } else {
            0
        }

    /**
     * Scans [pattern] for `(?<name>...)` constructs, invoking [onGroupName] with the raw text
     * between `(?<` and `>` while skipping escapes, `\Q...\E` blocks, character classes, and
     * lookbehinds.
     */
    private fun scanNamedGroups(pattern: String, onGroupName: (String) -> Unit) {
        var i = 0
        var inCharClass = false
        var charClassStart = -1
        var inQuote = false
        val len = pattern.length

        while (i < len) {
            val ch = pattern[i]

            if (inQuote) {
                if (ch == '\\' && i + 1 < len && pattern[i + 1] == 'E') {
                    inQuote = false
                    i += 2
                } else {
                    i++
                }
                continue
            }

            if (ch == '\\') {
                if (i + 1 < len && pattern[i + 1] == 'Q') {
                    inQuote = true
                    i += 2
                } else {
                    i += 2
                }
                continue
            }

            if (inCharClass) {
                if (ch == ']') {
                    val isFirstInClass = i == charClassStart + 1 ||
                        (i == charClassStart + 2 && pattern[charClassStart + 1] == '^')
                    if (!isFirstInClass) {
                        inCharClass = false
                    }
                }
                i++
                continue
            }

            if (ch == '[') {
                inCharClass = true
                charClassStart = i
                i++
                continue
            }

            if (ch == '(' && i + 2 < len && pattern[i + 1] == '?' && pattern[i + 2] == '<') {
                val nextIndex = i + 3
                if (nextIndex < len && (pattern[nextIndex] == '=' || pattern[nextIndex] == '!')) {
                    // Positive or negative lookbehind: (?<=...) or (?<!...)
                    i += 4
                    continue
                }
                val closeIndex = pattern.indexOf('>', startIndex = nextIndex)
                if (closeIndex != -1) {
                    val rawName = pattern.substring(nextIndex, closeIndex)
                    onGroupName(rawName)
                    i = closeIndex + 1
                    continue
                }
            }

            i++
        }
    }
}
