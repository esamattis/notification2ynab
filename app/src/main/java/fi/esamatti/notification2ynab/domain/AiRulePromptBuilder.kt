package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Notification snapshot included in a copied AI prompt, matching the exact fields evaluated by
 * [NotificationRuleEngine].
 */
@Serializable
private data class PromptNotificationSample(
    val appName: String,
    val packageName: String,
    val title: String,
    val message: String,
    val text: String? = null,
    val bigText: String? = null,
    val status: String,
    val matchedRuleName: String? = null,
)

/**
 * Existing rule summary included in a copied AI prompt so the AI can avoid conflicts, match user
 * conventions, and advise when an old rule should be edited, reordered, or removed.
 */
@Serializable
private data class PromptExistingRule(
    val packageName: String,
    val priority: Int,
    val enabled: Boolean,
    val name: String,
    val titleRegex: String? = null,
    val messageRegex: String? = null,
    val ignoreCase: Boolean,
    val direction: String,
    val payeeTemplate: String,
    val memoTemplate: String,
    val ynabAccountName: String? = null,
    val ynabFlagColor: String? = null,
    val dismissAfterImport: Boolean,
)

/**
 * Formats a self-contained prompt for an external AI chat containing selected recorded
 * notifications, existing rules for those apps, available open YNAB account names, and the
 * Notification2YNAB regex, template, and minimal JSON schema contract.
 */
object AiRulePromptBuilder {
    private val promptJson = Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val schemaExample: String = AiRuleJsonCodec.encode(
        AiRuleJsonPayload(
            packageName = "com.example.bank",
            name = "Card payment",
            titleRegex = null,
            messageRegex = """Paid (?<amount>-?\d+[.,]\d{2})\s*€ at (?<payee>.+)""",
            ignoreCase = true,
            direction = "EXPENSE",
            payeeTemplate = "{{payee}}",
            memoTemplate = "[{{time}}] {{title}}",
            ynabAccountName = "Checking",
            ynabFlagColor = null,
            dismissAfterImport = false,
        ),
    )

    /**
     * Builds a preformatted AI chat message for [notifications], including [existingRules] (sorted
     * by evaluation priority) and [openYnabAccounts] so the assistant can author minimal rule JSON
     * objects ready for one-by-one import into the Rule Editor.
     */
    fun buildPrompt(
        notifications: List<RecordedNotificationEntity>,
        existingRules: List<ParsingRuleEntity>,
        openYnabAccounts: List<YnabAccountEntity>,
    ): String {
        val sortedNotifications = notifications.sortedBy { entry ->
            entry.postTime.takeIf { it > 0L } ?: entry.receivedAt
        }
        val selectedPackages = sortedNotifications.map { it.packageName }.toSet()

        val notificationSamples = sortedNotifications.map { entry ->
            val effective = entry.effectiveMessage()
            val includeRawParts = !entry.bigText.isNullOrBlank() &&
                !entry.text.isNullOrBlank() &&
                entry.bigText != entry.text
            PromptNotificationSample(
                appName = entry.appName,
                packageName = entry.packageName,
                title = entry.title.orEmpty(),
                message = effective,
                text = if (includeRawParts) entry.text else null,
                bigText = if (includeRawParts) entry.bigText else null,
                status = entry.status.name,
                matchedRuleName = entry.matchedRuleName?.takeIf { it.isNotBlank() },
            )
        }

        val relevantRules = existingRules
            .filter { it.packageName in selectedPackages }
            .sortedWith(compareBy<ParsingRuleEntity>({ it.packageName }, { it.priority }, { it.id }))
            .map { rule ->
                PromptExistingRule(
                    packageName = rule.packageName,
                    priority = rule.priority,
                    enabled = rule.enabled,
                    name = rule.name,
                    titleRegex = rule.titleRegex,
                    messageRegex = rule.messageRegex,
                    ignoreCase = rule.ignoreCase,
                    direction = rule.direction.name,
                    payeeTemplate = rule.payeeTemplate,
                    memoTemplate = rule.memoTemplate,
                    ynabAccountName = rule.ynabAccountName,
                    ynabFlagColor = rule.ynabFlagColor?.apiValue,
                    dismissAfterImport = rule.dismissAfterImport,
                )
            }

        val accountNames = openYnabAccounts
            .filter { !it.closed }
            .map { it.name }
            .distinct()

        return buildString {
            appendLine("Create Notification2YNAB parsing rule(s) for the Android notification(s) below.")
            appendLine()
            appendLine("## How Notification2YNAB rules work")
            appendLine("- Rules are grouped by `packageName` and evaluated in ascending `priority` order; the first matching enabled rule wins.")
            appendLine("- `titleRegex` (optional) matches against `title` and `messageRegex` (optional) matches against `message` using Java `Pattern` / `Matcher.find()` (partial match unless anchored with `^...$`).")
            appendLine("- At least one of `titleRegex` or `messageRegex` must be non-null. If both are set, both must match.")
            appendLine("- `ignoreCase` (`true` by default) enables `CASE_INSENSITIVE | UNICODE_CASE`.")
            appendLine("- Named capture groups use `(?<name>...)`. Java/Android requires group names to match `[a-zA-Z][a-zA-Z0-9]*` (NO underscores, e.g. use `cardName`, not `card_name`). Do not repeat a group name in the same regex.")
            appendLine("- A named capture group `(?<amount>...)` is REQUIRED in `titleRegex` or `messageRegex`. Capture only the numeric amount (optional leading `-`, `−`, or `+`; decimal `.` or `,`; optional space/comma/dot thousands separators) without currency symbols.")
            appendLine("- `direction` is `\"EXPENSE\"` or `\"INFLOW\"`:")
            appendLine("  - `EXPENSE` negates positive amounts (e.g. `12.50` -> outflow `-12.50`; negative `-12.50` refund -> inflow `+12.50`).")
            appendLine("  - `INFLOW` preserves the captured sign (`12.50` -> inflow `+12.50`; `-12.50` -> outflow `-12.50`).")
            appendLine("- `payeeTemplate` (required, must render non-blank) and `memoTemplate` (optional) use `{{variableName}}` placeholders.")
            appendLine("- Built-in template variables always available: `{{app}}`, `{{title}}`, `{{message}}`, `{{time}}` (`HH:mm`), `{{amount}}`, plus any named capture groups you define.")
            appendLine("- `ynabFlagColor` is optional: `\"red\"`, `\"orange\"`, `\"yellow\"`, `\"green\"`, `\"blue\"`, `\"purple\"`, or `null`.")
            appendLine("- `ynabAccountName` should match one of the available YNAB account names below if clear, otherwise set to `null` and ask.")
            appendLine()
            appendLine("## Output instructions")
            appendLine("- The app imports ONE rule JSON object at a time (each JSON prefills the New Rule editor for review).")
            appendLine("- If one rule covers the notifications, output a single `json` code block with one JSON object.")
            appendLine("- If multiple rules are needed, output EACH rule in its own separate copyable `json` code block (do NOT wrap multiple rules in a JSON array), with a short label before each block.")
            appendLine("- Review the existing rules below for overlaps, ordering, or conventions. If any existing rule should be edited, reordered, disabled, or removed to avoid conflicts, tell me clearly.")
            appendLine("- Escape backslashes properly inside JSON strings (e.g. `\\\\d`, `\\\\s`).")
            appendLine()
            appendLine("## Rule JSON format")
            appendLine("```json")
            appendLine(schemaExample)
            appendLine("```")
            appendLine()
            appendLine("## Available YNAB accounts")
            if (accountNames.isEmpty()) {
                appendLine("(None synced yet — set `ynabAccountName` to `null`.)")
            } else {
                accountNames.forEach { name ->
                    appendLine("- $name")
                }
            }
            appendLine()
            appendLine("## Existing rules for selected app(s)")
            if (relevantRules.isEmpty()) {
                appendLine("(None yet.)")
            } else {
                appendLine("```json")
                appendLine(promptJson.encodeToString(relevantRules))
                appendLine("```")
            }
            appendLine()
            appendLine("## Selected notification(s)")
            appendLine("```json")
            appendLine(promptJson.encodeToString(notificationSamples))
            appendLine("```")
        }.trimEnd()
    }
}
