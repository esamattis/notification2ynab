package fi.esamatti.notification2ynab.domain

/**
 * Result of rendering a `{{variable}}` template against a map of variable values.
 *
 * @property rendered The rendered output string. Missing variables are replaced with an empty string.
 * @property missingVariables Distinct variable names referenced in the template that were absent
 *   from the provided values map, in order of appearance.
 */
data class TemplateRenderResult(
    val rendered: String,
    val missingVariables: List<String> = emptyList(),
) {
    /** `true` when every variable referenced by the template was present in the values map. */
    val isComplete: Boolean get() = missingVariables.isEmpty()
}

/**
 * Parser, validator, and renderer for `{{variableName}}` notification templates.
 *
 * Supports optional whitespace inside braces (e.g. `{{ payee }}`). Built-in variables are
 * `app`, `title`, `message`, `time`, and `amount`.
 */
object NotificationTemplate {
    /** Built-in template variables always available during rule evaluation. */
    val BUILT_IN_VARIABLES: Set<String> = setOf("app", "title", "message", "time", "amount")

    private val variableNamePattern = Regex("^[a-zA-Z][a-zA-Z0-9]*$")

    /**
     * Returns the distinct variable names referenced in [template], in order of first appearance.
     * Malformed or empty placeholders are ignored; use [validateTemplate] to report syntax errors.
     */
    fun listTemplateVariables(template: String): List<String> {
        val names = LinkedHashSet<String>()
        var i = 0
        val len = template.length
        while (i < len) {
            if (i + 1 < len && template[i] == '{' && template[i + 1] == '{') {
                val closeIndex = template.indexOf("}}", startIndex = i + 2)
                if (closeIndex == -1) break
                val nestedOpen = template.indexOf("{{", startIndex = i + 2)
                if (nestedOpen != -1 && nestedOpen < closeIndex) {
                    i = nestedOpen
                    continue
                }
                val name = template.substring(i + 2, closeIndex).trim()
                if (name.isNotEmpty() && variableNamePattern.matches(name)) {
                    names.add(name)
                }
                i = closeIndex + 2
            } else {
                i++
            }
        }
        return names.toList()
    }

    /**
     * Validates [template] syntax (unclosed `{{`, unmatched `}}`, empty or malformed names) and
     * checks that every referenced variable is present in [availableNames].
     *
     * Returns an empty list if the template is valid.
     */
    fun validateTemplate(
        template: String,
        availableNames: Set<String> = BUILT_IN_VARIABLES,
    ): List<String> {
        val errors = mutableListOf<String>()
        var i = 0
        val len = template.length

        while (i < len) {
            if (i + 1 < len && template[i] == '}' && template[i + 1] == '}') {
                errors.add("Unmatched closing '}}' at position $i.")
                i += 2
                continue
            }

            if (i + 1 < len && template[i] == '{' && template[i + 1] == '{') {
                val closeIndex = template.indexOf("}}", startIndex = i + 2)
                if (closeIndex == -1) {
                    errors.add("Unclosed '{{' at position $i.")
                    break
                }
                val nestedOpen = template.indexOf("{{", startIndex = i + 2)
                if (nestedOpen != -1 && nestedOpen < closeIndex) {
                    errors.add("Unclosed '{{' at position $i.")
                    i = nestedOpen
                    continue
                }
                val rawContent = template.substring(i + 2, closeIndex).trim()
                when {
                    rawContent.isEmpty() -> {
                        errors.add("Empty template variable '{{}}' at position $i.")
                    }
                    !variableNamePattern.matches(rawContent) -> {
                        errors.add("Invalid template variable name '$rawContent'.")
                    }
                    rawContent !in availableNames -> {
                        errors.add("Unknown template variable '$rawContent'.")
                    }
                }
                i = closeIndex + 2
                continue
            }

            i++
        }

        return errors
    }

    /**
     * Renders [template] by substituting every `{{variableName}}` placeholder with its value from
     * [values]. Missing variables are recorded in [TemplateRenderResult.missingVariables] and
     * substituted with an empty string.
     */
    fun renderTemplate(
        template: String,
        values: Map<String, String>,
    ): TemplateRenderResult {
        val out = StringBuilder(template.length)
        val missing = LinkedHashSet<String>()
        var i = 0
        val len = template.length

        while (i < len) {
            if (i + 1 < len && template[i] == '{' && template[i + 1] == '{') {
                val closeIndex = template.indexOf("}}", startIndex = i + 2)
                if (closeIndex != -1) {
                    val nestedOpen = template.indexOf("{{", startIndex = i + 2)
                    if (nestedOpen == -1 || nestedOpen > closeIndex) {
                        val name = template.substring(i + 2, closeIndex).trim()
                        if (name.isNotEmpty() && variableNamePattern.matches(name)) {
                            val replacement = values[name]
                            if (replacement != null) {
                                out.append(replacement)
                            } else {
                                missing.add(name)
                            }
                            i = closeIndex + 2
                            continue
                        }
                    }
                }
            }
            out.append(template[i])
            i++
        }

        return TemplateRenderResult(
            rendered = out.toString(),
            missingVariables = missing.toList(),
        )
    }
}
