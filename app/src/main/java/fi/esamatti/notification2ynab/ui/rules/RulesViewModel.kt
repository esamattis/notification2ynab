package fi.esamatti.notification2ynab.ui.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import fi.esamatti.notification2ynab.data.repository.AppRepository
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.domain.AiRuleJsonCodec
import fi.esamatti.notification2ynab.domain.AiRuleParseResult
import fi.esamatti.notification2ynab.domain.NotificationRegex
import fi.esamatti.notification2ynab.domain.NotificationRuleEngine
import fi.esamatti.notification2ynab.domain.ParsedAiRule
import fi.esamatti.notification2ynab.domain.RuleEvaluationInput
import fi.esamatti.notification2ynab.domain.RuleMatchResult
import fi.esamatti.notification2ynab.domain.toRuleEvaluationInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Parsing rules belonging to a single monitored app, ordered by `priority ASC, id ASC`.
 *
 * @property packageName Android package name of the monitored app.
 * @property appName Human-readable display name of the app.
 * @property appEnabled Whether notification monitoring is currently enabled for this app.
 * @property rules Parsing rules configured for [packageName] in evaluation order.
 */
data class AppRuleGroup(
    val packageName: String,
    val appName: String,
    val appEnabled: Boolean,
    val rules: List<ParsingRuleEntity>,
)

/**
 * Editable form state for creating or updating a [ParsingRuleEntity] in the Rule Editor.
 */
data class RuleDraft(
    val id: Long = 0L,
    val packageName: String = "",
    val name: String = "",
    val titleRegex: String = "",
    val messageRegex: String = "",
    val ignoreCase: Boolean = true,
    val direction: TransactionDirection = TransactionDirection.EXPENSE,
    val payeeTemplate: String = "{{payee}}",
    val memoTemplate: String = DEFAULT_MEMO_TEMPLATE,
    val ynabAccountId: String? = null,
    val ynabAccountName: String? = null,
    val ynabFlagColor: YnabFlagColor? = null,
    val dismissAfterImport: Boolean = false,
    val enabled: Boolean = false,
    val priority: Int = 0,
    val createdAt: Long = 0L,
) {
    /** Converts this form draft into a [ParsingRuleEntity] for validation, live testing, or saving. */
    fun toEntity(now: Long): ParsingRuleEntity = ParsingRuleEntity(
        id = id,
        packageName = packageName.trim(),
        name = name.trim(),
        enabled = enabled,
        priority = priority,
        titleRegex = titleRegex.takeIf { it.isNotBlank() },
        messageRegex = messageRegex.takeIf { it.isNotBlank() },
        ignoreCase = ignoreCase,
        direction = direction,
        payeeTemplate = payeeTemplate,
        memoTemplate = memoTemplate,
        ynabAccountId = ynabAccountId?.takeIf { it.isNotBlank() },
        ynabAccountName = ynabAccountName?.takeIf { it.isNotBlank() },
        ynabFlagColor = ynabFlagColor,
        dismissAfterImport = dismissAfterImport,
        createdAt = if (createdAt > 0L) createdAt else now,
        updatedAt = now,
    )

    companion object {
        /** Default memo template pre-filled for newly created rules. */
        const val DEFAULT_MEMO_TEMPLATE = "[{{time}}] {{title}}"

        /** Builds an editable [RuleDraft] from an existing persisted [ParsingRuleEntity]. */
        fun fromEntity(entity: ParsingRuleEntity): RuleDraft = RuleDraft(
            id = entity.id,
            packageName = entity.packageName,
            name = entity.name,
            titleRegex = entity.titleRegex.orEmpty(),
            messageRegex = entity.messageRegex.orEmpty(),
            ignoreCase = entity.ignoreCase,
            direction = entity.direction,
            payeeTemplate = entity.payeeTemplate,
            memoTemplate = entity.memoTemplate,
            ynabAccountId = entity.ynabAccountId,
            ynabAccountName = entity.ynabAccountName,
            ynabFlagColor = entity.ynabFlagColor,
            dismissAfterImport = entity.dismissAfterImport,
            enabled = entity.enabled,
            priority = entity.priority,
            createdAt = entity.createdAt,
        )
    }
}

/**
 * Result of converting a [ParsedAiRule] into an editable [RuleDraft], tracking when an AI-suggested
 * [unmatchedAccountName] did not match any currently cached open YNAB account.
 */
internal data class ImportedRuleDraftResult(
    val draft: RuleDraft,
    val unmatchedAccountName: String? = null,
)

/**
 * Maps a [ParsedAiRule] into an unsaved [RuleDraft] for the Rule Editor, resolving
 * [ParsedAiRule.ynabAccountName] against [openAccounts] (exact match first, then case-insensitive)
 * and falling back to sensible defaults when optional fields are omitted.
 */
internal fun buildDraftFromAiRule(
    parsed: ParsedAiRule,
    monitoredApps: List<MonitoredAppEntity>,
    openAccounts: List<YnabAccountEntity>,
): ImportedRuleDraftResult {
    val resolvedPackage = parsed.packageName?.takeIf { it.isNotBlank() }
        ?: monitoredApps.firstOrNull { it.enabled }?.packageName
        ?: monitoredApps.firstOrNull()?.packageName
        ?: ""

    val requestedAccountName = parsed.ynabAccountName?.trim()?.takeIf { it.isNotEmpty() }
    val matchedAccount = if (requestedAccountName != null) {
        openAccounts.firstOrNull { it.name == requestedAccountName }
            ?: openAccounts.firstOrNull { it.name.equals(requestedAccountName, ignoreCase = true) }
    } else {
        null
    }
    val unmatchedAccountName = if (requestedAccountName != null && matchedAccount == null) {
        requestedAccountName
    } else {
        null
    }

    return ImportedRuleDraftResult(
        draft = RuleDraft(
            packageName = resolvedPackage,
            name = parsed.name.orEmpty(),
            titleRegex = parsed.titleRegex.orEmpty(),
            messageRegex = parsed.messageRegex.orEmpty(),
            ignoreCase = parsed.ignoreCase,
            direction = parsed.direction,
            payeeTemplate = parsed.payeeTemplate ?: "{{payee}}",
            memoTemplate = parsed.memoTemplate ?: RuleDraft.DEFAULT_MEMO_TEMPLATE,
            ynabAccountId = matchedAccount?.id,
            ynabAccountName = matchedAccount?.name,
            ynabFlagColor = parsed.ynabFlagColor,
            dismissAfterImport = parsed.dismissAfterImport,
            enabled = matchedAccount != null,
        ),
        unmatchedAccountName = unmatchedAccountName,
    )
}

/**
 * Live evaluation result of the current [RuleDraft] against a recorded historical notification,
 * including the resolved template [variables] (`{{name}}` -> value) for display in the editor.
 */
data class NotificationLiveTestResult(
    val notification: RecordedNotificationEntity,
    val matchResult: RuleMatchResult,
    val variables: Map<String, String>,
)

/**
 * Immutable state for the open Rule Editor dialog, including live validation, discovered named
 * capture groups, custom sample testing, and live testing against recent recorded notifications.
 */
data class RuleEditorState(
    val draft: RuleDraft,
    val isEditing: Boolean,
    val validationErrors: List<String>,
    val discoveredGroups: List<String>,
    val customSampleTitle: String,
    val customSampleMessage: String,
    val customSampleResult: RuleMatchResult?,
    val customSampleVariables: Map<String, String>,
    val recentResults: List<NotificationLiveTestResult>,
    val hasAttemptedSave: Boolean,
    val isSaving: Boolean,
)

/**
 * Immutable UI state rendered by [RulesScreen].
 */
data class RulesUiState(
    val groups: List<AppRuleGroup> = emptyList(),
    val monitoredApps: List<MonitoredAppEntity> = emptyList(),
    val hasEnabledMonitoredApps: Boolean = false,
    val totalRuleCount: Int = 0,
    val openAccounts: List<YnabAccountEntity> = emptyList(),
    val hasYnabPlanConfigured: Boolean = false,
    val editorState: RuleEditorState? = null,
)

/** Internal mutable state for the Rule Editor before combining with Room flows. */
private data class EditorLocalState(
    val draft: RuleDraft,
    val isEditing: Boolean,
    val customSampleTitle: String = "",
    val customSampleMessage: String = "",
    val hasAttemptedSave: Boolean = false,
    val isSaving: Boolean = false,
)

/**
 * ViewModel for the Rules tab managing grouped parsing rules, rule priority reordering,
 * enable/disable validation, rule CRUD, and real-time rule testing against recorded notifications.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RulesViewModel(
    private val repository: AppRepository,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val editorLocalState = MutableStateFlow<EditorLocalState?>(null)
    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** One-shot user-facing status or validation messages to display in a snackbar. */
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val openAccountsFlow = settingsStore.settings
        .map { it.ynabPlanId }
        .distinctUntilChanged()
        .flatMapLatest { planId ->
            if (planId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                repository.observeOpenYnabAccounts(planId)
            }
        }

    private val editorRecentNotificationsFlow = editorLocalState
        .map { it?.draft?.packageName?.takeIf { pkg -> pkg.isNotBlank() } }
        .distinctUntilChanged()
        .flatMapLatest { packageName ->
            if (packageName == null) {
                flowOf(emptyList())
            } else {
                repository.observeRecentNotificationsForPackage(packageName, limit = LIVE_TEST_LIMIT)
            }
        }

    private val baseDataFlow = combine(
        repository.observeMonitoredApps(),
        repository.observeAllRules(),
        openAccountsFlow,
        settingsStore.settings.map { !it.ynabPlanId.isNullOrBlank() }.distinctUntilChanged(),
    ) { monitoredApps, rules, openAccounts, hasPlan ->
        BaseRulesData(
            monitoredApps = monitoredApps,
            rules = rules,
            openAccounts = openAccounts,
            hasYnabPlanConfigured = hasPlan,
        )
    }

    /** Reactive UI state for [RulesScreen] and [RuleEditorSheet]. */
    val uiState: StateFlow<RulesUiState> = combine(
        baseDataFlow,
        editorLocalState,
        editorRecentNotificationsFlow,
    ) { base, localEditor, recentNotifications ->
        val appsByPackage = base.monitoredApps.associateBy { it.packageName }
        val rulesByPackage = base.rules.groupBy { it.packageName }

        val packageNames = LinkedHashSet<String>().apply {
            base.monitoredApps
                .filter { it.enabled || rulesByPackage.containsKey(it.packageName) }
                .sortedBy { it.appName.lowercase() }
                .forEach { add(it.packageName) }
            rulesByPackage.keys.sorted().forEach { add(it) }
        }

        val groups = packageNames.mapNotNull { pkg ->
            val pkgRules = rulesByPackage[pkg]
                .orEmpty()
                .sortedWith(compareBy<ParsingRuleEntity>({ it.priority }, { it.id }))
            if (pkgRules.isEmpty()) return@mapNotNull null
            val app = appsByPackage[pkg]
            AppRuleGroup(
                packageName = pkg,
                appName = app?.appName ?: pkg,
                appEnabled = app?.enabled ?: false,
                rules = pkgRules,
            )
        }.sortedBy { it.appName.lowercase() }

        val editorState = localEditor?.let { local ->
            buildEditorState(
                local = local,
                appsByPackage = appsByPackage,
                recentNotifications = recentNotifications,
            )
        }

        RulesUiState(
            groups = groups,
            monitoredApps = base.monitoredApps.sortedBy { it.appName.lowercase() },
            hasEnabledMonitoredApps = base.monitoredApps.any { it.enabled },
            totalRuleCount = base.rules.size,
            openAccounts = base.openAccounts,
            hasYnabPlanConfigured = base.hasYnabPlanConfigured,
            editorState = editorState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RulesUiState(),
    )

    /**
     * Opens the Rule Editor for creating a new rule, optionally pre-selecting [prefillPackageName]
     * and seeding the Live Test Panel's custom sample with [prefillSampleTitle] and
     * [prefillSampleMessage] (e.g. when launched from History's "Create rule from notification").
     */
    fun openNewRule(
        prefillPackageName: String? = null,
        prefillSampleTitle: String? = null,
        prefillSampleMessage: String? = null,
    ) {
        val state = uiState.value
        val defaultPackage = prefillPackageName?.takeIf { it.isNotBlank() }
            ?: state.monitoredApps.firstOrNull { it.enabled }?.packageName
            ?: state.monitoredApps.firstOrNull()?.packageName
            ?: ""
        val defaultAccount = state.openAccounts.singleOrNull()

        editorLocalState.value = EditorLocalState(
            draft = RuleDraft(
                packageName = defaultPackage,
                ynabAccountId = defaultAccount?.id,
                ynabAccountName = defaultAccount?.name,
                enabled = defaultAccount != null,
            ),
            isEditing = false,
            customSampleTitle = prefillSampleTitle.orEmpty(),
            customSampleMessage = prefillSampleMessage.orEmpty(),
        )
    }

    /**
     * Parses a single AI-generated rule JSON string and opens the Rule Editor prefilled with its
     * fields without saving immediately.
     *
     * @return An inline error message if [rawJson] could not be parsed as a single rule, or `null`
     *   when the Rule Editor was opened successfully.
     */
    fun openNewRuleFromJson(rawJson: String): String? {
        return when (val parsed = AiRuleJsonCodec.decode(rawJson)) {
            is AiRuleParseResult.Error -> parsed.message
            is AiRuleParseResult.Success -> {
                val state = uiState.value
                val imported = buildDraftFromAiRule(
                    parsed = parsed.rule,
                    monitoredApps = state.monitoredApps,
                    openAccounts = state.openAccounts,
                )
                editorLocalState.value = EditorLocalState(
                    draft = imported.draft,
                    isEditing = false,
                )
                imported.unmatchedAccountName?.let { missingAccount ->
                    _snackbarMessages.tryEmit(
                        "YNAB account \"$missingAccount\" was not found. Select an account in the YNAB tab.",
                    )
                }
                null
            }
        }
    }

    /** Opens the Rule Editor pre-populated with an existing [rule]. */
    fun openEditRule(rule: ParsingRuleEntity) {
        editorLocalState.value = EditorLocalState(
            draft = RuleDraft.fromEntity(rule),
            isEditing = true,
        )
    }

    /**
     * Opens the Rule Editor for a new rule pre-filled with a copy of [rule]. The copy is not
     * persisted until saved; it gets a fresh id, creation time and end-of-list priority on save.
     */
    fun openDuplicateRule(rule: ParsingRuleEntity) {
        editorLocalState.value = EditorLocalState(
            draft = RuleDraft.fromEntity(rule).copy(
                id = 0L,
                name = "${rule.name} (copy)",
                priority = 0,
                createdAt = 0L,
            ),
            isEditing = false,
        )
    }

    /** Closes the Rule Editor without saving unsaved changes. */
    fun dismissEditor() {
        editorLocalState.value = null
    }

    /** Replaces the current [RuleDraft] inside the open Rule Editor. */
    fun updateDraft(transform: (RuleDraft) -> RuleDraft) {
        editorLocalState.update { current ->
            current?.copy(draft = transform(current.draft))
        }
    }

    /** Updates the custom sample notification title and message inside the Live Test Panel. */
    fun updateCustomSample(title: String, message: String) {
        editorLocalState.update { current ->
            current?.copy(
                customSampleTitle = title,
                customSampleMessage = message,
            )
        }
    }

    /**
     * Validates [draft] via [NotificationRuleEngine.validateRule] and persists it via
     * [AppRepository.saveRule]. New rules are appended to the end of their app's priority order.
     */
    fun saveRule(draft: RuleDraft) {
        val now = System.currentTimeMillis()
        val entity = draft.toEntity(now)
        val errors = NotificationRuleEngine.validateRule(entity)
        if (draft.packageName.isBlank()) {
            editorLocalState.update { it?.copy(hasAttemptedSave = true) }
            _snackbarMessages.tryEmit("Select a monitored app before saving.")
            return
        }
        if (errors.isNotEmpty()) {
            editorLocalState.update { it?.copy(hasAttemptedSave = true) }
            return
        }

        editorLocalState.update { it?.copy(isSaving = true, hasAttemptedSave = true) }
        viewModelScope.launch {
            try {
                // Ensure the parent monitored_apps row exists to satisfy the Room foreign key.
                if (repository.getMonitoredApp(entity.packageName) == null) {
                    repository.setMonitoredAppEnabled(
                        packageName = entity.packageName,
                        appName = entity.packageName,
                        enabled = true,
                        now = now,
                    )
                }
                repository.saveRule(entity)
                val actionLabel = if (entity.id == 0L) "Created" else "Updated"
                editorLocalState.value = null
                _snackbarMessages.tryEmit("$actionLabel rule '${entity.name}'.")
            } catch (e: Exception) {
                editorLocalState.update { it?.copy(isSaving = false) }
                _snackbarMessages.tryEmit(e.message ?: "Failed to save rule.")
            }
        }
    }

    /**
     * Enables or disables [rule]. Enabling a rule without a selected YNAB account (or with other
     * validation errors) is refused with a snackbar message and opens the Rule Editor so the user
     * can fix it immediately.
     */
    fun toggleRuleEnabled(rule: ParsingRuleEntity, enabled: Boolean) {
        if (enabled) {
            if (rule.ynabAccountId.isNullOrBlank() || rule.ynabAccountName.isNullOrBlank()) {
                _snackbarMessages.tryEmit("Select a YNAB account before enabling this rule.")
                openEditRule(rule.copy(enabled = true))
                return
            }
            val errors = NotificationRuleEngine.validateRule(rule.copy(enabled = true))
            if (errors.isNotEmpty()) {
                _snackbarMessages.tryEmit(errors.first())
                openEditRule(rule.copy(enabled = true))
                return
            }
        }

        viewModelScope.launch {
            repository.setRuleEnabled(id = rule.id, enabled = enabled)
        }
    }

    /** Moves [rule] one position earlier in evaluation priority within its app. */
    fun moveRuleUp(rule: ParsingRuleEntity) {
        reorderWithinPackage(rule, delta = -1)
    }

    /** Moves [rule] one position later in evaluation priority within its app. */
    fun moveRuleDown(rule: ParsingRuleEntity) {
        reorderWithinPackage(rule, delta = +1)
    }

    /** Permanently deletes [rule] from the database. */
    fun deleteRule(rule: ParsingRuleEntity) {
        viewModelScope.launch {
            repository.deleteRule(rule.id)
            _snackbarMessages.tryEmit("Deleted rule '${rule.name}'.")
        }
    }

    private fun reorderWithinPackage(rule: ParsingRuleEntity, delta: Int) {
        viewModelScope.launch {
            val currentOrder = repository.getRulesForPackage(rule.packageName)
                .sortedWith(compareBy<ParsingRuleEntity>({ it.priority }, { it.id }))
            val index = currentOrder.indexOfFirst { it.id == rule.id }
            val targetIndex = index + delta
            if (index == -1 || targetIndex !in currentOrder.indices) return@launch

            val reordered = currentOrder.toMutableList()
            val moved = reordered.removeAt(index)
            reordered.add(targetIndex, moved)
            repository.reorderRules(reordered.map { it.id })
        }
    }

    private fun buildEditorState(
        local: EditorLocalState,
        appsByPackage: Map<String, MonitoredAppEntity>,
        recentNotifications: List<RecordedNotificationEntity>,
    ): RuleEditorState {
        val draftEntity = local.draft.toEntity(now = 0L)
        val validationErrors = buildList {
            if (local.draft.packageName.isBlank()) {
                add("Select a monitored app.")
            }
            addAll(NotificationRuleEngine.validateRule(draftEntity))
        }

        val discoveredGroups = LinkedHashSet<String>().apply {
            if (local.draft.titleRegex.isNotBlank()) {
                addAll(NotificationRegex.extractNamedGroupNames(local.draft.titleRegex))
            }
            if (local.draft.messageRegex.isNotBlank()) {
                addAll(NotificationRegex.extractNamedGroupNames(local.draft.messageRegex))
            }
        }.toList()

        val appName = appsByPackage[local.draft.packageName]?.appName
            ?: local.draft.packageName.ifBlank { "App" }

        val customSampleInput = RuleEvaluationInput(
            packageName = local.draft.packageName,
            appName = appName,
            title = local.customSampleTitle,
            message = local.customSampleMessage,
            timestampMillis = System.currentTimeMillis(),
        )

        val customSampleResult = if (
            local.customSampleTitle.isNotBlank() || local.customSampleMessage.isNotBlank()
        ) {
            NotificationRuleEngine.testSingleRule(customSampleInput, draftEntity)
        } else {
            null
        }

        val customSampleVariables = NotificationRuleEngine.buildTemplateVariables(
            input = customSampleInput,
            captures = extractCaptures(customSampleResult),
        )

        val recentResults = recentNotifications.map { notification ->
            val input = notification.toRuleEvaluationInput()
            val matchResult = NotificationRuleEngine.testSingleRule(
                input = input,
                rule = draftEntity,
            )
            NotificationLiveTestResult(
                notification = notification,
                matchResult = matchResult,
                variables = NotificationRuleEngine.buildTemplateVariables(
                    input = input,
                    captures = extractCaptures(matchResult),
                ),
            )
        }

        return RuleEditorState(
            draft = local.draft,
            isEditing = local.isEditing,
            validationErrors = validationErrors,
            discoveredGroups = discoveredGroups,
            customSampleTitle = local.customSampleTitle,
            customSampleMessage = local.customSampleMessage,
            customSampleResult = customSampleResult,
            customSampleVariables = customSampleVariables,
            recentResults = recentResults,
            hasAttemptedSave = local.hasAttemptedSave,
            isSaving = local.isSaving,
        )
    }

    private fun extractCaptures(result: RuleMatchResult?): Map<String, String> = when (result) {
        is RuleMatchResult.Matched -> result.captures
        is RuleMatchResult.InvalidMatch -> result.captures
        RuleMatchResult.NoMatch, null -> emptyMap()
    }

    private data class BaseRulesData(
        val monitoredApps: List<MonitoredAppEntity>,
        val rules: List<ParsingRuleEntity>,
        val openAccounts: List<YnabAccountEntity>,
        val hasYnabPlanConfigured: Boolean,
    )

    companion object {
        private const val LIVE_TEST_LIMIT = 30
    }
}
