package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.NotificationPayload
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.PayloadJson
import fi.esamatti.notification2ynab.data.repository.AppRepository
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.service.FeedbackNotifier
import fi.esamatti.notification2ynab.service.NotificationDismissBus
import fi.esamatti.notification2ynab.worker.ImportScheduler
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/**
 * Persistence boundary used by [NotificationProcessor] so the processing pipeline can be tested
 * with lightweight in-memory fakes while backed by [AppRepository] in production.
 */
interface NotificationStorage {
    /** Returns the [MonitoredAppEntity] for [packageName], or `null` if not configured. */
    suspend fun getMonitoredApp(packageName: String): MonitoredAppEntity?

    /** Returns enabled parsing rules for [packageName] ordered by `priority ASC, id ASC`. */
    suspend fun getEnabledRulesForPackage(packageName: String): List<ParsingRuleEntity>

    /** Loads a parsing rule by primary key [id], or `null` if it no longer exists. */
    suspend fun getRuleById(id: Long): ParsingRuleEntity?

    /** Loads a previously recorded notification by primary key [id], or `null` if missing. */
    suspend fun getNotificationById(id: Long): RecordedNotificationEntity?

    /**
     * Finds the newest non-test recorded notification matching Android [notificationKey], or
     * `null` if none has been recorded yet.
     */
    suspend fun findLatestByNotificationKey(notificationKey: String): RecordedNotificationEntity?

    /** Inserts a newly recorded notification and returns its generated row ID. */
    suspend fun insertNotification(entity: RecordedNotificationEntity): Long

    /** Persists updates to an existing [RecordedNotificationEntity]. */
    suspend fun updateNotification(entity: RecordedNotificationEntity)

    /**
     * Finds the most recent non-test imported or queued notification matching [accountId],
     * [amountMilliunits], and case-insensitive [payee] received at or after [sinceTimestamp],
     * excluding row [excludeId].
     */
    suspend fun findRecentDuplicate(
        accountId: String,
        amountMilliunits: Long,
        payee: String,
        sinceTimestamp: Long,
        excludeId: Long,
    ): RecordedNotificationEntity?

    /**
     * Finds the most recent non-test notification recorded under the same Android
     * [notificationKey] with the same [amountMilliunits], received at or after [sinceTimestamp]
     * (excluding row [excludeId]), whose status is `IMPORTED`, `PENDING`, `RETRYING`,
     * `DUPLICATE`, or `DELETED`.
     */
    suspend fun findRecentByNotificationKey(
        notificationKey: String,
        amountMilliunits: Long,
        sinceTimestamp: Long,
        excludeId: Long,
    ): RecordedNotificationEntity?
}

/**
 * Production [NotificationStorage] adapter delegating directly to [AppRepository].
 */
class RepositoryNotificationStorage(
    private val repository: AppRepository,
) : NotificationStorage {
    override suspend fun getMonitoredApp(packageName: String): MonitoredAppEntity? =
        repository.getMonitoredApp(packageName)

    override suspend fun getEnabledRulesForPackage(packageName: String): List<ParsingRuleEntity> =
        repository.getEnabledRulesForPackage(packageName)

    override suspend fun getRuleById(id: Long): ParsingRuleEntity? =
        repository.getRuleById(id)

    override suspend fun getNotificationById(id: Long): RecordedNotificationEntity? =
        repository.getNotificationById(id)

    override suspend fun findLatestByNotificationKey(notificationKey: String): RecordedNotificationEntity? =
        repository.findLatestNotificationByKey(notificationKey)

    override suspend fun insertNotification(entity: RecordedNotificationEntity): Long =
        repository.insertNotification(entity)

    override suspend fun updateNotification(entity: RecordedNotificationEntity) {
        repository.updateNotification(entity)
    }

    override suspend fun findRecentDuplicate(
        accountId: String,
        amountMilliunits: Long,
        payee: String,
        sinceTimestamp: Long,
        excludeId: Long,
    ): RecordedNotificationEntity? =
        repository.findRecentDuplicate(
            accountId = accountId,
            amountMilliunits = amountMilliunits,
            payee = payee,
            sinceTimestamp = sinceTimestamp,
            excludeId = excludeId,
        )

    override suspend fun findRecentByNotificationKey(
        notificationKey: String,
        amountMilliunits: Long,
        sinceTimestamp: Long,
        excludeId: Long,
    ): RecordedNotificationEntity? =
        repository.findRecentNotificationByKey(
            notificationKey = notificationKey,
            amountMilliunits = amountMilliunits,
            sinceTimestamp = sinceTimestamp,
            excludeId = excludeId,
        )
}

/**
 * Outcome of processing or reprocessing a notification through [NotificationProcessor].
 */
sealed interface ProcessOutcome {
    /** Notification originated from an app that is not monitored or is currently disabled. */
    data object IgnoredApp : ProcessOutcome

    /**
     * Notification was dropped by the monitored app's ongoing/group-summary filter or because it
     * was an unchanged in-place update of an already-recorded notification key.
     */
    data object FilteredOut : ProcessOutcome

    /** Notification was recorded locally but did not match any enabled parsing rule. */
    data class Unmatched(val notificationId: Long) : ProcessOutcome

    /** A parsing rule matched the regexes but failed extraction, validation, or account lookup. */
    data class InvalidMatch(
        val notificationId: Long,
        val reason: String,
    ) : ProcessOutcome

    /**
     * The transaction repeats one already imported or queued: either a re-post under the same
     * notification key with the same amount, or the same account, amount, and payee within the
     * duplicate window.
     */
    data class Duplicate(
        val notificationId: Long,
        val duplicateOfId: Long,
    ) : ProcessOutcome

    /** Notification matched a rule and was enqueued for background YNAB import. */
    data class Scheduled(
        val notificationId: Long,
        val transaction: ParsedTransaction,
    ) : ProcessOutcome

    /** Reprocessing was requested for a notification ID that no longer exists in storage. */
    data class NotFound(val notificationId: Long) : ProcessOutcome

    /**
     * Reprocessing was refused because the notification already has a YNAB transaction; re-queueing
     * it would post a second transaction.
     */
    data class AlreadyImported(val notificationId: Long) : ProcessOutcome
}

/**
 * Shared notification processing pipeline used by live notification listening
 * ([fi.esamatti.notification2ynab.service.YnabNotificationListenerService]),
 * synthetic test notifications, and manual History retry/re-run actions.
 */
class NotificationProcessor(
    private val storage: NotificationStorage,
    private val settingsStore: SettingsStore,
    private val importScheduler: ImportScheduler,
    private val feedbackNotifier: FeedbackNotifier,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val onDismissNotification: (String) -> Unit = NotificationDismissBus::requestDismiss,
) {
    private val processingMutex = Mutex()

    /** Convenience constructor wiring [AppRepository] via [RepositoryNotificationStorage]. */
    constructor(
        repository: AppRepository,
        settingsStore: SettingsStore,
        importScheduler: ImportScheduler,
        feedbackNotifier: FeedbackNotifier,
        zoneId: ZoneId = ZoneId.systemDefault(),
        onDismissNotification: (String) -> Unit = NotificationDismissBus::requestDismiss,
    ) : this(
        storage = RepositoryNotificationStorage(repository),
        settingsStore = settingsStore,
        importScheduler = importScheduler,
        feedbackNotifier = feedbackNotifier,
        zoneId = zoneId,
        onDismissNotification = onDismissNotification,
    )

    /**
     * Filters, records, evaluates parsing rules for, deduplicates, and enqueues an incoming
     * [payload] for YNAB import.
     *
     * Calls are serialized via [processingMutex] so rapid back-to-back `onNotificationPosted`
     * callbacks cannot race past the in-place update or duplicate checks.
     *
     * When [isTest] is `true`, monitored-app enablement, ongoing/group-summary filters, and
     * unchanged in-place update suppression are bypassed so users can exercise rules with
     * synthetic test notifications.
     *
     * When [isTest] is `false` and [notificationKey] matches the latest recorded non-test
     * notification with identical `(packageName, title, text, bigText)`:
     * - If [suppressUnchangedUpdate] is `true` (key is still active), the callback is treated as
     *   an Android in-place refresh and silently dropped as [ProcessOutcome.FilteredOut].
     * - If [suppressUnchangedUpdate] is `false` (key was removed/dismissed, or unknown after a
     *   restart) and `payload.postTime > 0` matches the recorded row's `postTime`, the callback is
     *   treated as an exact OS/app re-delivery of the same notification and dropped as
     *   [ProcessOutcome.FilteredOut] (re-dismissing the notification if the prior row was already
     *   `IMPORTED` or `DUPLICATE` under a rule with `dismissAfterImport`). A genuinely new payment
     *   reusing the key has a different `postTime` and is processed normally.
     *
     * When [ignoreDuplicates] is `true` and `settings.duplicateWindowSeconds > 0` (duplicate
     * detection not turned off), a matched non-test transaction is recorded as
     * [NotificationStatus.DUPLICATE] instead of being scheduled when either:
     * - **Same notification key:** a row with the same [notificationKey] and the same parsed
     *   amount was imported, queued, suppressed as a duplicate, or deleted from YNAB within
     *   `max(KEY_REPEAT_WINDOW_MILLIS, duplicateWindowSeconds)`. This catches apps (for example
     *   Google Wallet) that re-post an old transaction notification under the same key with a new
     *   `postTime`, minutes to an hour later, sometimes with a renamed merchant. Payee and text
     *   are ignored; a changed amount is imported normally.
     * - **Same transaction:** `(accountId, amountMilliunits, payee)` was imported or queued within
     *   `duplicateWindowSeconds`, which covers apps without stable keys and the same payment
     *   reported by two notifications.
     *
     * A suppressed duplicate dismisses its source notification if the matched rule has
     * `dismissAfterImport` enabled, and posts duplicate feedback linking to the original import.
     */
    suspend fun processIncomingNotification(
        payload: NotificationPayload,
        notificationKey: String?,
        isTest: Boolean = false,
        ignoreDuplicates: Boolean = true,
        suppressUnchangedUpdate: Boolean = true,
    ): ProcessOutcome = processingMutex.withLock {
        if (!isTest) {
            val monitoredApp = storage.getMonitoredApp(payload.packageName)
            if (monitoredApp == null || !monitoredApp.enabled) {
                return@withLock ProcessOutcome.IgnoredApp
            }
            if (monitoredApp.ignoreOngoing && payload.isOngoing) {
                return@withLock ProcessOutcome.FilteredOut
            }
            if (monitoredApp.ignoreGroupSummary && payload.isGroupSummary) {
                return@withLock ProcessOutcome.FilteredOut
            }
            if (!notificationKey.isNullOrBlank()) {
                val latestForKey = storage.findLatestByNotificationKey(notificationKey)
                if (latestForKey != null && latestForKey.hasSameContentAs(payload)) {
                    val isExactRedelivery =
                        !suppressUnchangedUpdate &&
                            payload.postTime > 0L &&
                            latestForKey.postTime == payload.postTime
                    if (suppressUnchangedUpdate || isExactRedelivery) {
                        if (
                            isExactRedelivery &&
                            (latestForKey.status == NotificationStatus.IMPORTED ||
                                latestForKey.status == NotificationStatus.DUPLICATE)
                        ) {
                            val rule = latestForKey.matchedRuleId?.let { storage.getRuleById(it) }
                            if (rule?.dismissAfterImport == true) {
                                onDismissNotification(notificationKey)
                            }
                        }
                        return@withLock ProcessOutcome.FilteredOut
                    }
                }
            }
        }

        val initialEntity = RecordedNotificationEntity(
            packageName = payload.packageName,
            appName = payload.appName,
            title = payload.title,
            text = payload.text,
            bigText = payload.bigText,
            payloadJson = PayloadJson.encode(payload),
            notificationKey = notificationKey,
            postTime = payload.postTime,
            receivedAt = payload.receivedAt,
            status = NotificationStatus.UNMATCHED,
            isTest = isTest,
        )
        val notificationId = storage.insertNotification(initialEntity)
        val recorded = initialEntity.copy(id = notificationId)

        val rules = storage.getEnabledRulesForPackage(payload.packageName)
        val evaluationInput = payload.toRuleEvaluationInput(zoneId = zoneId)

        evaluateAndUpdate(
            recorded = recorded,
            evaluationInput = evaluationInput,
            rules = rules,
            checkDuplicates = ignoreDuplicates,
            persistUnmatchedReset = false,
        )
    }

    /**
     * Returns the original import that [recorded] repeats under the same notification key and
     * [amountMilliunits] within [windowMillis], or `null`. Test rows and rows without a key never
     * match. When the newest match is itself a [NotificationStatus.DUPLICATE], its `duplicateOfId`
     * is followed so the new row and its feedback point at the original import (falling back to
     * the duplicate row if the original no longer exists).
     */
    private suspend fun findKeyRepeat(
        recorded: RecordedNotificationEntity,
        amountMilliunits: Long,
        windowMillis: Long,
    ): RecordedNotificationEntity? {
        val key = recorded.notificationKey
        if (recorded.isTest || key.isNullOrBlank()) return null
        val match = storage.findRecentByNotificationKey(
            notificationKey = key,
            amountMilliunits = amountMilliunits,
            sinceTimestamp = (recorded.receivedAt - windowMillis).coerceAtLeast(0L),
            excludeId = recorded.id,
        ) ?: return null
        if (match.status != NotificationStatus.DUPLICATE) return match
        return match.duplicateOfId?.let { storage.getNotificationById(it) } ?: match
    }

    private fun RecordedNotificationEntity.hasSameContentAs(payload: NotificationPayload): Boolean =
        packageName == payload.packageName &&
            title == payload.title &&
            text == payload.text &&
            bigText == payload.bigText

    /**
     * Re-evaluates enabled parsing rules against a previously recorded notification and, if
     * matched, resets it to [NotificationStatus.PENDING] and schedules a fresh YNAB import.
     *
     * Duplicate suppression is intentionally skipped because reprocessing is an explicit user
     * retry/import action. Rows that are already [NotificationStatus.IMPORTED] are left untouched
     * and return [ProcessOutcome.AlreadyImported], so a re-run can never post a second transaction.
     */
    suspend fun reprocessNotification(notificationId: Long): ProcessOutcome {
        val existing = storage.getNotificationById(notificationId)
            ?: return ProcessOutcome.NotFound(notificationId)
        if (existing.status == NotificationStatus.IMPORTED) {
            return ProcessOutcome.AlreadyImported(notificationId)
        }

        val evaluationInput = try {
            PayloadJson.decode(existing.payloadJson).toRuleEvaluationInput(zoneId = zoneId)
        } catch (_: Exception) {
            existing.toRuleEvaluationInput(zoneId = zoneId)
        }
        val rules = storage.getEnabledRulesForPackage(existing.packageName)

        return evaluateAndUpdate(
            recorded = existing,
            evaluationInput = evaluationInput,
            rules = rules,
            checkDuplicates = false,
            persistUnmatchedReset = true,
        )
    }

    private suspend fun evaluateAndUpdate(
        recorded: RecordedNotificationEntity,
        evaluationInput: RuleEvaluationInput,
        rules: List<ParsingRuleEntity>,
        checkDuplicates: Boolean,
        persistUnmatchedReset: Boolean,
    ): ProcessOutcome {
        return when (val matchResult = NotificationRuleEngine.evaluateRules(evaluationInput, rules)) {
            RuleMatchResult.NoMatch -> {
                if (persistUnmatchedReset) {
                    storage.updateNotification(
                        recorded.copy(
                            status = NotificationStatus.UNMATCHED,
                            matchedRuleId = null,
                            matchedRuleName = null,
                            parsedAmountMilliunits = null,
                            parsedPayee = null,
                            parsedMemo = null,
                            ynabAccountId = null,
                            ynabAccountName = null,
                            duplicateOfId = null,
                            errorMessage = null,
                        ),
                    )
                }
                ProcessOutcome.Unmatched(recorded.id)
            }

            is RuleMatchResult.InvalidMatch -> {
                storage.updateNotification(
                    recorded.copy(
                        status = NotificationStatus.FAILED,
                        matchedRuleId = matchResult.rule.id,
                        matchedRuleName = matchResult.rule.name,
                        duplicateOfId = null,
                        errorMessage = matchResult.reason,
                    ),
                )
                if (!recorded.isTest) {
                    feedbackNotifier.notifyFailed(
                        appName = recorded.appName,
                        title = recorded.title,
                        errorMessage = matchResult.reason,
                    )
                }
                ProcessOutcome.InvalidMatch(recorded.id, matchResult.reason)
            }

            is RuleMatchResult.Matched -> {
                val tx = matchResult.transaction
                val accountId = tx.ynabAccountId?.takeIf { it.isNotBlank() }
                if (accountId == null) {
                    val reason = "Rule '${matchResult.rule.name}' has no YNAB account selected."
                    storage.updateNotification(
                        recorded.copy(
                            status = NotificationStatus.FAILED,
                            matchedRuleId = matchResult.rule.id,
                            matchedRuleName = matchResult.rule.name,
                            parsedAmountMilliunits = tx.amountMilliunits,
                            parsedPayee = tx.payeeName,
                            parsedMemo = tx.memo.ifBlank { null },
                            ynabAccountId = null,
                            ynabAccountName = tx.ynabAccountName,
                            duplicateOfId = null,
                            errorMessage = reason,
                        ),
                    )
                    if (!recorded.isTest) {
                        feedbackNotifier.notifyFailed(
                            appName = recorded.appName,
                            title = recorded.title,
                            errorMessage = reason,
                        )
                    }
                    return ProcessOutcome.InvalidMatch(recorded.id, reason)
                }

                val settings = settingsStore.current()
                if (checkDuplicates && settings.duplicateWindowSeconds > 0) {
                    val windowMillis = settings.duplicateWindowSeconds * 1000L
                    val duplicate = findKeyRepeat(
                        recorded = recorded,
                        amountMilliunits = tx.amountMilliunits,
                        windowMillis = maxOf(KEY_REPEAT_WINDOW_MILLIS, windowMillis),
                    ) ?: storage.findRecentDuplicate(
                        accountId = accountId,
                        amountMilliunits = tx.amountMilliunits,
                        payee = tx.payeeName,
                        sinceTimestamp = (recorded.receivedAt - windowMillis).coerceAtLeast(0L),
                        excludeId = recorded.id,
                    )
                    if (duplicate != null) {
                        storage.updateNotification(
                            recorded.copy(
                                status = NotificationStatus.DUPLICATE,
                                matchedRuleId = matchResult.rule.id,
                                matchedRuleName = matchResult.rule.name,
                                parsedAmountMilliunits = tx.amountMilliunits,
                                parsedPayee = tx.payeeName,
                                parsedMemo = tx.memo.ifBlank { null },
                                ynabAccountId = accountId,
                                ynabAccountName = tx.ynabAccountName,
                                duplicateOfId = duplicate.id,
                                errorMessage = null,
                            ),
                        )
                        if (
                            matchResult.rule.dismissAfterImport &&
                            !recorded.notificationKey.isNullOrBlank() &&
                            !recorded.isTest
                        ) {
                            onDismissNotification(recorded.notificationKey)
                        }
                        feedbackNotifier.notifyDuplicate(
                            notificationId = recorded.id,
                            payee = tx.payeeName,
                            amountMilliunits = tx.amountMilliunits,
                            originalTransactionId = duplicate.ynabTransactionId
                                .takeIf { duplicate.status != NotificationStatus.DELETED },
                            accountId = duplicate.ynabAccountId ?: accountId,
                            planId = settings.ynabPlanId,
                        )
                        return ProcessOutcome.Duplicate(
                            notificationId = recorded.id,
                            duplicateOfId = duplicate.id,
                        )
                    }
                }

                storage.updateNotification(
                    recorded.copy(
                        status = NotificationStatus.PENDING,
                        matchedRuleId = matchResult.rule.id,
                        matchedRuleName = matchResult.rule.name,
                        parsedAmountMilliunits = tx.amountMilliunits,
                        parsedPayee = tx.payeeName,
                        parsedMemo = tx.memo.ifBlank { null },
                        ynabAccountId = accountId,
                        ynabAccountName = tx.ynabAccountName,
                        duplicateOfId = null,
                        errorMessage = null,
                    ),
                )
                importScheduler.scheduleImport(recorded.id)
                ProcessOutcome.Scheduled(
                    notificationId = recorded.id,
                    transaction = tx,
                )
            }
        }
    }

    companion object {
        /**
         * Minimum look-back for the same-notification-key repeat check (24 hours). Long enough for
         * Google Wallet's re-posts (seen up to ~50 minutes after the original), short enough that a
         * notification key reused much later (for example after an app's ID counter resets) is
         * treated as a new payment.
         */
        const val KEY_REPEAT_WINDOW_MILLIS: Long = 24L * 60L * 60L * 1000L
    }
}
