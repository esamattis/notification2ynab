package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Minimal JSON representation of a single parsing rule exchanged with an external AI chat.
 *
 * All properties are nullable/optional so partially-specified AI drafts can still prefill the
 * Rule Editor for user review, validation, and live testing before saving.
 */
@Serializable
data class AiRuleJsonPayload(
    val packageName: String? = null,
    val name: String? = null,
    val titleRegex: String? = null,
    val messageRegex: String? = null,
    val ignoreCase: Boolean? = null,
    val direction: String? = null,
    val payeeTemplate: String? = null,
    val memoTemplate: String? = null,
    val ynabAccountName: String? = null,
    val ynabFlagColor: String? = null,
    val dismissAfterImport: Boolean? = null,
)

/**
 * Validated single-rule draft parsed from AI-generated JSON, ready to prefill the Rule Editor.
 *
 * Unlike [fi.esamatti.notification2ynab.data.db.ParsingRuleEntity], regex and template validity
 * are intentionally deferred to the Rule Editor so the user can inspect, tweak, and live-test
 * AI suggestions interactively before saving.
 */
data class ParsedAiRule(
    val packageName: String?,
    val name: String?,
    val titleRegex: String?,
    val messageRegex: String?,
    val ignoreCase: Boolean,
    val direction: TransactionDirection,
    val payeeTemplate: String?,
    val memoTemplate: String?,
    val ynabAccountName: String?,
    val ynabFlagColor: YnabFlagColor?,
    val dismissAfterImport: Boolean,
)

/** Outcome of parsing a user-pasted AI rule JSON string via [AiRuleJsonCodec.decode]. */
sealed interface AiRuleParseResult {
    /** JSON decoded into a single [ParsedAiRule] draft. */
    data class Success(val rule: ParsedAiRule) : AiRuleParseResult

    /** Input was malformed, contained multiple rules, or had invalid enum values. */
    data class Error(val message: String) : AiRuleParseResult
}

/**
 * Encodes and decodes minimal single-rule JSON payloads used for AI-assisted rule authoring.
 *
 * Decoding automatically strips a surrounding Markdown code fence (e.g. ```` ```json ... ``` ````),
 * rejects multi-rule arrays with an actionable error message, and validates enum fields
 * (`direction`, `ynabFlagColor`).
 */
object AiRuleJsonCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
    }

    private val fencedBlockRegex = Regex("""(?m)^[ \t]*```[^\r\n]*\r?\n([\s\S]*?)^[ \t]*```[ \t]*\r?$""")

    private val knownKeys = setOf(
        "packageName",
        "name",
        "titleRegex",
        "messageRegex",
        "ignoreCase",
        "direction",
        "payeeTemplate",
        "memoTemplate",
        "ynabAccountName",
        "ynabFlagColor",
        "dismissAfterImport",
    )

    /** Serializes [payload] as pretty-printed minimal rule JSON. */
    fun encode(payload: AiRuleJsonPayload): String =
        json.encodeToString(AiRuleJsonPayload.serializer(), payload)

    /**
     * Parses a user-pasted JSON string (optionally wrapped in a single Markdown code fence) into
     * a [ParsedAiRule] or a user-facing [AiRuleParseResult.Error].
     */
    fun decode(rawInput: String): AiRuleParseResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return AiRuleParseResult.Error("Paste a rule JSON object to import.")
        }

        val jsonCandidate = extractJsonCandidate(trimmed)
            ?: return AiRuleParseResult.Error(
                "Multiple code blocks found. Paste one rule JSON object at a time.",
            )

        val rootElement = try {
            json.parseToJsonElement(jsonCandidate)
        } catch (e: SerializationException) {
            return AiRuleParseResult.Error("Invalid JSON: ${e.message ?: "could not parse input."}")
        } catch (e: IllegalArgumentException) {
            return AiRuleParseResult.Error("Invalid JSON: ${e.message ?: "could not parse input."}")
        }

        val ruleObject = when (rootElement) {
            is JsonObject -> rootElement
            is JsonArray -> {
                return AiRuleParseResult.Error(
                    "JSON arrays are not supported. Paste one rule JSON object at a time.",
                )
            }
            else -> {
                return AiRuleParseResult.Error("Expected a JSON object representing a single rule.")
            }
        }

        if (ruleObject.keys.none { it in knownKeys }) {
            return AiRuleParseResult.Error("JSON does not contain any recognized rule fields.")
        }

        val payload = try {
            json.decodeFromJsonElement(AiRuleJsonPayload.serializer(), ruleObject)
        } catch (e: SerializationException) {
            return AiRuleParseResult.Error("Invalid rule field types: ${e.message ?: "could not decode rule."}")
        } catch (e: IllegalArgumentException) {
            return AiRuleParseResult.Error("Invalid rule field types: ${e.message ?: "could not decode rule."}")
        }

        val direction = parseDirection(payload.direction)
            ?: return AiRuleParseResult.Error(
                "Unknown direction \"${payload.direction}\". Expected \"EXPENSE\" or \"INFLOW\".",
            )

        val flagColor = parseFlagColor(payload.ynabFlagColor)
        if (flagColor is FlagColorParseResult.Invalid) {
            return AiRuleParseResult.Error(
                "Unknown ynabFlagColor \"${payload.ynabFlagColor}\". Expected one of: " +
                    "${YnabFlagColor.entries.joinToString(", ") { it.apiValue }}, or null.",
            )
        }

        return AiRuleParseResult.Success(
            ParsedAiRule(
                packageName = payload.packageName?.trim()?.takeIf { it.isNotEmpty() },
                name = payload.name?.trim(),
                titleRegex = payload.titleRegex,
                messageRegex = payload.messageRegex,
                ignoreCase = payload.ignoreCase ?: true,
                direction = direction,
                payeeTemplate = payload.payeeTemplate,
                memoTemplate = payload.memoTemplate,
                ynabAccountName = payload.ynabAccountName?.trim()?.takeIf { it.isNotEmpty() },
                ynabFlagColor = (flagColor as FlagColorParseResult.Valid).color,
                dismissAfterImport = payload.dismissAfterImport ?: false,
            ),
        )
    }

    /**
     * Extracts the JSON text from [trimmed]. Returns `null` when multiple fenced blocks are
     * detected so the caller can prompt the user to paste one rule at a time.
     */
    private fun extractJsonCandidate(trimmed: String): String? {
        val matches = fencedBlockRegex.findAll(trimmed).toList()
        return when (matches.size) {
            0 -> trimmed
            1 -> matches.single().groupValues[1].trim()
            else -> null
        }
    }

    private fun parseDirection(raw: String?): TransactionDirection? {
        if (raw.isNullOrBlank()) return TransactionDirection.EXPENSE
        val normalized = raw.trim().uppercase()
        return TransactionDirection.entries.firstOrNull { it.name == normalized }
    }

    private sealed interface FlagColorParseResult {
        data class Valid(val color: YnabFlagColor?) : FlagColorParseResult
        data object Invalid : FlagColorParseResult
    }

    private fun parseFlagColor(raw: String?): FlagColorParseResult {
        if (raw.isNullOrBlank() || raw.trim().equals("none", ignoreCase = true)) {
            return FlagColorParseResult.Valid(null)
        }
        val parsed = YnabFlagColor.fromApiValue(raw)
        return if (parsed != null) {
            FlagColorParseResult.Valid(parsed)
        } else {
            FlagColorParseResult.Invalid
        }
    }
}
