package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.NotificationPayload
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Normalized notification fields passed into [NotificationRuleEngine] for rule matching.
 *
 * @property packageName Android package name of the originating app.
 * @property appName Human-readable label of the originating app (exposed as `{{app}}`).
 * @property title Notification title (exposed as `{{title}}`).
 * @property message Effective notification body text (exposed as `{{message}}`).
 * @property timestampMillis Event timestamp in epoch milliseconds used for `dateIso` and `time`.
 * @property zoneId Time zone used to format `dateIso` (`yyyy-MM-dd`) and `clockTime` (`HH:mm`).
 */
data class RuleEvaluationInput(
    val packageName: String,
    val appName: String,
    val title: String,
    val message: String,
    val timestampMillis: Long,
    val zoneId: ZoneId = ZoneId.systemDefault(),
)

/**
 * Returns the preferred message body of a [NotificationPayload], favoring [NotificationPayload.bigText]
 * when non-blank so expanded notifications are not truncated, falling back to [NotificationPayload.text],
 * and finally an empty string.
 */
fun NotificationPayload.effectiveMessage(): String =
    bigText?.takeIf { it.isNotBlank() }
        ?: text?.takeIf { it.isNotBlank() }
        ?: ""

/**
 * Converts a [NotificationPayload] into a [RuleEvaluationInput], preferring [NotificationPayload.postTime]
 * when positive and falling back to [NotificationPayload.receivedAt].
 */
fun NotificationPayload.toRuleEvaluationInput(
    zoneId: ZoneId = ZoneId.systemDefault(),
): RuleEvaluationInput = RuleEvaluationInput(
    packageName = packageName,
    appName = appName,
    title = title.orEmpty(),
    message = effectiveMessage(),
    timestampMillis = postTime.takeIf { it > 0L } ?: receivedAt,
    zoneId = zoneId,
)

/**
 * Returns the preferred message body of a [RecordedNotificationEntity], favoring
 * [RecordedNotificationEntity.bigText] over [RecordedNotificationEntity.text].
 */
fun RecordedNotificationEntity.effectiveMessage(): String =
    bigText?.takeIf { it.isNotBlank() }
        ?: text?.takeIf { it.isNotBlank() }
        ?: ""

/**
 * Converts a [RecordedNotificationEntity] into a [RuleEvaluationInput] for replay or live rule testing.
 */
fun RecordedNotificationEntity.toRuleEvaluationInput(
    zoneId: ZoneId = ZoneId.systemDefault(),
): RuleEvaluationInput = RuleEvaluationInput(
    packageName = packageName,
    appName = appName,
    title = title.orEmpty(),
    message = effectiveMessage(),
    timestampMillis = postTime.takeIf { it > 0L } ?: receivedAt,
    zoneId = zoneId,
)

/**
 * Transaction fields extracted from a notification by a matching [ParsingRuleEntity].
 *
 * @property amountMilliunits Signed YNAB milliunits (outflows negative, inflows positive).
 * @property payeeName Rendered and trimmed payee name.
 * @property memo Rendered and trimmed memo (empty string if the rule's memo template is blank).
 * @property dateIso Transaction date formatted as `yyyy-MM-dd` in the evaluation time zone.
 * @property clockTime Transaction time formatted as `HH:mm` in the evaluation time zone.
 * @property ynabAccountId Target YNAB account UUID configured on the rule, if any.
 * @property ynabAccountName Cached display name of the target YNAB account, if any.
 * @property flagColor Optional YNAB flag color configured on the rule.
 * @property dismissAfterImport Whether the source notification should be dismissed after import.
 */
data class ParsedTransaction(
    val amountMilliunits: Long,
    val payeeName: String,
    val memo: String,
    val dateIso: String,
    val clockTime: String,
    val ynabAccountId: String?,
    val ynabAccountName: String?,
    val flagColor: YnabFlagColor?,
    val dismissAfterImport: Boolean,
)

/**
 * Outcome of evaluating one or more [ParsingRuleEntity] instances against a [RuleEvaluationInput].
 */
sealed interface RuleMatchResult {
    /** A rule matched and produced a valid [ParsedTransaction]. */
    data class Matched(
        val rule: ParsingRuleEntity,
        val captures: Map<String, String>,
        val transaction: ParsedTransaction,
    ) : RuleMatchResult

    /** No candidate rule's regex patterns matched the notification. */
    data object NoMatch : RuleMatchResult

    /**
     * A rule was selected (or its regexes matched), but transaction extraction failed due to an
     * invalid regex, conflicting captures, unparseable amount, or invalid/empty template output.
     */
    data class InvalidMatch(
        val rule: ParsingRuleEntity,
        val reason: String,
        val captures: Map<String, String> = emptyMap(),
    ) : RuleMatchResult
}

/**
 * Validates and evaluates regex + template [ParsingRuleEntity] rules against notifications.
 *
 * Candidate rules for a package are evaluated in `priority ASC, id ASC` order. The first rule
 * whose configured regexes match (or whose configuration is invalid) determines the result.
 */
object NotificationRuleEngine {
    private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * Validates a [ParsingRuleEntity] before saving or enabling it.
     *
     * Checks rule name, regex presence and syntax, presence of an `amount` named capture group,
     * payee/memo template syntax and variable availability, and YNAB account selection when enabled.
     * Returns an empty list if valid.
     */
    fun validateRule(rule: ParsingRuleEntity): List<String> {
        val errors = mutableListOf<String>()

        if (rule.name.isBlank()) {
            errors.add("Rule name is required.")
        }

        val titlePattern = rule.titleRegex?.takeIf { it.isNotBlank() }
        val messagePattern = rule.messageRegex?.takeIf { it.isNotBlank() }

        if (titlePattern == null && messagePattern == null) {
            errors.add("At least one of title regex or message regex is required.")
        }

        val discoveredGroups = LinkedHashSet<String>()
        var regexesValid = true

        if (titlePattern != null) {
            val error = NotificationRegex.validate(titlePattern, rule.ignoreCase)
            if (error != null) {
                errors.add("Title regex: $error")
                regexesValid = false
            } else {
                discoveredGroups.addAll(NotificationRegex.extractNamedGroupNames(titlePattern))
            }
        }

        if (messagePattern != null) {
            val error = NotificationRegex.validate(messagePattern, rule.ignoreCase)
            if (error != null) {
                errors.add("Message regex: $error")
                regexesValid = false
            } else {
                discoveredGroups.addAll(NotificationRegex.extractNamedGroupNames(messagePattern))
            }
        }

        if (regexesValid && (titlePattern != null || messagePattern != null) && "amount" !in discoveredGroups) {
            errors.add("A named capture group (?<amount>...) is required in the title or message regex.")
        }

        val availableVariables = NotificationTemplate.BUILT_IN_VARIABLES + discoveredGroups

        if (rule.payeeTemplate.isBlank()) {
            errors.add("Payee template is required.")
        } else {
            for (err in NotificationTemplate.validateTemplate(rule.payeeTemplate, availableVariables)) {
                errors.add("Payee template: $err")
            }
        }

        if (rule.memoTemplate.isNotBlank()) {
            for (err in NotificationTemplate.validateTemplate(rule.memoTemplate, availableVariables)) {
                errors.add("Memo template: $err")
            }
        }

        if (rule.enabled && (rule.ynabAccountId.isNullOrBlank() || rule.ynabAccountName.isNullOrBlank())) {
            errors.add("An enabled rule must have a YNAB account selected.")
        }

        return errors
    }

    /**
     * Evaluates [rules] matching [input.packageName] in `priority ASC, id ASC` order.
     *
     * Disabled rules are skipped unless [includeDisabled] is `true`. Returns the first
     * [RuleMatchResult.Matched] or [RuleMatchResult.InvalidMatch], or [RuleMatchResult.NoMatch]
     * if no rule matched.
     */
    fun evaluateRules(
        input: RuleEvaluationInput,
        rules: List<ParsingRuleEntity>,
        includeDisabled: Boolean = false,
    ): RuleMatchResult {
        val candidates = rules
            .asSequence()
            .filter { it.packageName == input.packageName }
            .filter { includeDisabled || it.enabled }
            .sortedWith(compareBy<ParsingRuleEntity>({ it.priority }, { it.id }))

        for (rule in candidates) {
            val result = evaluateSingle(input, rule)
            if (result !is RuleMatchResult.NoMatch) {
                return result
            }
        }
        return RuleMatchResult.NoMatch
    }

    /**
     * Evaluates a single [rule] against [input] regardless of whether the rule is enabled,
     * intended for live testing in the Rule Editor.
     */
    fun testSingleRule(
        input: RuleEvaluationInput,
        rule: ParsingRuleEntity,
    ): RuleMatchResult = evaluateSingle(input, rule)

    /**
     * Builds the ordered map of template variables (`{{name}}` -> value) available for [input]
     * and the given regex [captures], matching the exact precedence used during rule evaluation:
     * built-ins (`app`, `title`, `message`, `time`) followed by captured groups (including `amount`).
     */
    fun buildTemplateVariables(
        input: RuleEvaluationInput,
        captures: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val zonedTime = Instant.ofEpochMilli(input.timestampMillis).atZone(input.zoneId)
        val clockTime = TIME_FORMATTER.format(zonedTime)
        return LinkedHashMap<String, String>(
            NotificationTemplate.BUILT_IN_VARIABLES.size + captures.size,
        ).apply {
            put("app", input.appName)
            put("title", input.title)
            put("message", input.message)
            put("time", clockTime)
            putAll(captures)
        }
    }

    private fun evaluateSingle(
        input: RuleEvaluationInput,
        rule: ParsingRuleEntity,
    ): RuleMatchResult {
        val titlePattern = rule.titleRegex?.takeIf { it.isNotBlank() }
        val messagePattern = rule.messageRegex?.takeIf { it.isNotBlank() }

        if (titlePattern == null && messagePattern == null) {
            return RuleMatchResult.InvalidMatch(
                rule = rule,
                reason = "Rule has neither a title regex nor a message regex.",
            )
        }

        val compiledTitle = if (titlePattern != null) {
            try {
                NotificationRegex.compile(titlePattern, rule.ignoreCase)
            } catch (e: IllegalArgumentException) {
                return RuleMatchResult.InvalidMatch(
                    rule = rule,
                    reason = "Invalid title regex: ${e.message}",
                )
            }
        } else {
            null
        }

        val compiledMessage = if (messagePattern != null) {
            try {
                NotificationRegex.compile(messagePattern, rule.ignoreCase)
            } catch (e: IllegalArgumentException) {
                return RuleMatchResult.InvalidMatch(
                    rule = rule,
                    reason = "Invalid message regex: ${e.message}",
                )
            }
        } else {
            null
        }

        val titleCaptures = if (compiledTitle != null) {
            NotificationRegex.findCaptures(compiledTitle, input.title)
                ?: return RuleMatchResult.NoMatch
        } else {
            emptyMap()
        }

        val messageCaptures = if (compiledMessage != null) {
            NotificationRegex.findCaptures(compiledMessage, input.message)
                ?: return RuleMatchResult.NoMatch
        } else {
            emptyMap()
        }

        val mergedCaptures = LinkedHashMap<String, String>(titleCaptures.size + messageCaptures.size)
        mergedCaptures.putAll(titleCaptures)
        for ((key, value) in messageCaptures) {
            val existing = mergedCaptures[key]
            if (existing != null && existing != value) {
                return RuleMatchResult.InvalidMatch(
                    rule = rule,
                    reason = "Conflicting values for capture group '$key': '$existing' vs '$value'.",
                    captures = mergedCaptures,
                )
            }
            mergedCaptures[key] = value
        }

        val rawAmount = mergedCaptures["amount"]?.takeIf { it.isNotBlank() }
            ?: return RuleMatchResult.InvalidMatch(
                rule = rule,
                reason = "Matched notification did not capture a non-empty 'amount' group.",
                captures = mergedCaptures,
            )

        val amountMilliunits = AmountParser.toYnabMilliunits(rawAmount, rule.direction)
            ?: return RuleMatchResult.InvalidMatch(
                rule = rule,
                reason = "Could not parse amount '$rawAmount'.",
                captures = mergedCaptures,
            )

        val zonedTime = Instant.ofEpochMilli(input.timestampMillis).atZone(input.zoneId)
        val dateIso = DATE_FORMATTER.format(zonedTime)
        val clockTime = TIME_FORMATTER.format(zonedTime)

        val templateValues = buildTemplateVariables(input, mergedCaptures)

        val payeeResult = NotificationTemplate.renderTemplate(rule.payeeTemplate, templateValues)
        if (!payeeResult.isComplete) {
            return RuleMatchResult.InvalidMatch(
                rule = rule,
                reason = "Payee template references missing variables: ${payeeResult.missingVariables.joinToString(", ")}.",
                captures = mergedCaptures,
            )
        }
        val renderedPayee = payeeResult.rendered.trim()
        if (renderedPayee.isEmpty()) {
            return RuleMatchResult.InvalidMatch(
                rule = rule,
                reason = "Rendered payee is blank.",
                captures = mergedCaptures,
            )
        }

        val renderedMemo = if (rule.memoTemplate.isBlank()) {
            ""
        } else {
            val memoResult = NotificationTemplate.renderTemplate(rule.memoTemplate, templateValues)
            if (!memoResult.isComplete) {
                return RuleMatchResult.InvalidMatch(
                    rule = rule,
                    reason = "Memo template references missing variables: ${memoResult.missingVariables.joinToString(", ")}.",
                    captures = mergedCaptures,
                )
            }
            memoResult.rendered.trim()
        }

        return RuleMatchResult.Matched(
            rule = rule,
            captures = mergedCaptures,
            transaction = ParsedTransaction(
                amountMilliunits = amountMilliunits,
                payeeName = renderedPayee,
                memo = renderedMemo,
                dateIso = dateIso,
                clockTime = clockTime,
                ynabAccountId = rule.ynabAccountId,
                ynabAccountName = rule.ynabAccountName,
                flagColor = rule.ynabFlagColor,
                dismissAfterImport = rule.dismissAfterImport,
            ),
        )
    }
}
