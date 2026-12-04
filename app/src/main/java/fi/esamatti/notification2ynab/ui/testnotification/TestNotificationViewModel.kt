package fi.esamatti.notification2ynab.ui.testnotification

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.NotificationPayload
import fi.esamatti.notification2ynab.data.repository.AppRepository
import fi.esamatti.notification2ynab.domain.AmountParser
import fi.esamatti.notification2ynab.domain.NotificationProcessor
import fi.esamatti.notification2ynab.domain.NotificationRuleEngine
import fi.esamatti.notification2ynab.domain.ProcessOutcome
import fi.esamatti.notification2ynab.domain.RuleEvaluationInput
import fi.esamatti.notification2ynab.domain.RuleMatchResult
import fi.esamatti.notification2ynab.domain.effectiveMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Result banner shown after submitting a synthetic test notification to [NotificationProcessor].
 *
 * @property message Human-readable outcome description.
 * @property isError Whether the outcome represents a validation or processing failure.
 */
data class PipelineOutcomeBanner(
    val message: String,
    val isError: Boolean,
)

/**
 * Immutable UI state rendered by [TestNotificationDialog].
 */
data class TestNotificationUiState(
    val monitoredApps: List<MonitoredAppEntity> = emptyList(),
    val selectedPackageName: String = "",
    val selectedAppName: String = "",
    val useCustomPackage: Boolean = false,
    val customPackageName: String = "",
    val recentNotifications: List<RecordedNotificationEntity> = emptyList(),
    val title: String = "",
    val message: String = "",
    val includeDisabledRules: Boolean = false,
    val dryRunResult: RuleMatchResult? = null,
    val dryRunError: String? = null,
    val pipelineBanner: PipelineOutcomeBanner? = null,
    val isRunningDryRun: Boolean = false,
    val isSendingToPipeline: Boolean = false,
) {
    /** Effective package name targeted by dry run and pipeline actions. */
    val effectivePackageName: String
        get() = if (useCustomPackage) customPackageName.trim() else selectedPackageName.trim()

    /** Effective display app name used for `{{app}}` template substitution and recording. */
    val effectiveAppName: String
        get() = if (useCustomPackage) {
            customPackageName.trim().ifEmpty { "Test App" }
        } else {
            selectedAppName.ifBlank { selectedPackageName.trim().ifEmpty { "Test App" } }
        }
}

/** Internal mutable input and execution state owned by [TestNotificationViewModel]. */
private data class TestNotificationLocalState(
    val selectedPackageName: String = "",
    val useCustomPackage: Boolean = false,
    val customPackageName: String = "",
    val title: String = "",
    val message: String = "",
    val includeDisabledRules: Boolean = false,
    val dryRunResult: RuleMatchResult? = null,
    val dryRunError: String? = null,
    val pipelineBanner: PipelineOutcomeBanner? = null,
    val isRunningDryRun: Boolean = false,
    val isSendingToPipeline: Boolean = false,
)

/**
 * ViewModel backing [TestNotificationDialog] for running dry-run rule evaluations and
 * sending synthetic test notifications through [NotificationProcessor].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TestNotificationViewModel(
    private val repository: AppRepository,
    private val notificationProcessor: NotificationProcessor,
) : ViewModel() {

    private val localState = MutableStateFlow(TestNotificationLocalState())
    private val monitoredAppsFlow = repository.observeMonitoredApps()

    private val effectivePackageFlow = combine(monitoredAppsFlow, localState) { apps, local ->
        resolveTargetApp(apps, local).first
    }.distinctUntilChanged()

    private val recentNotificationsFlow = effectivePackageFlow.flatMapLatest { packageName ->
        if (packageName.isBlank()) {
            flowOf(emptyList())
        } else {
            repository.observeRecentNotificationsForPackage(packageName = packageName, limit = 15)
        }
    }

    /** Reactive UI state combining monitored apps, recent notifications, inputs, and test results. */
    val uiState: StateFlow<TestNotificationUiState> = combine(
        monitoredAppsFlow,
        recentNotificationsFlow,
        localState,
    ) { apps, recentNotifications, local ->
        val (resolvedPkg, resolvedName) = resolveTargetApp(apps, local)
        TestNotificationUiState(
            monitoredApps = apps,
            selectedPackageName = resolvedPkg,
            selectedAppName = resolvedName,
            useCustomPackage = local.useCustomPackage,
            customPackageName = local.customPackageName,
            recentNotifications = recentNotifications,
            title = local.title,
            message = local.message,
            includeDisabledRules = local.includeDisabledRules,
            dryRunResult = local.dryRunResult,
            dryRunError = local.dryRunError,
            pipelineBanner = local.pipelineBanner,
            isRunningDryRun = local.isRunningDryRun,
            isSendingToPipeline = local.isSendingToPipeline,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TestNotificationUiState(),
    )

    /** Selects a monitored app by [packageName] and exits custom-package mode. */
    fun selectMonitoredApp(packageName: String) {
        localState.update {
            it.copy(
                selectedPackageName = packageName,
                useCustomPackage = false,
                dryRunResult = null,
                dryRunError = null,
                pipelineBanner = null,
            )
        }
    }

    /** Switches the app selector into custom package name entry mode. */
    fun enableCustomPackageMode() {
        localState.update {
            it.copy(
                useCustomPackage = true,
                dryRunResult = null,
                dryRunError = null,
                pipelineBanner = null,
            )
        }
    }

    /** Updates the custom Android package name input. */
    fun updateCustomPackageName(packageName: String) {
        localState.update {
            it.copy(
                customPackageName = packageName,
                dryRunResult = null,
                dryRunError = null,
                pipelineBanner = null,
            )
        }
    }

    /** Populates title and message fields from a previously recorded notification. */
    fun loadFromRecordedNotification(notification: RecordedNotificationEntity) {
        localState.update {
            it.copy(
                title = notification.title.orEmpty(),
                message = notification.effectiveMessage(),
                dryRunResult = null,
                dryRunError = null,
                pipelineBanner = null,
            )
        }
    }

    /** Updates the test notification title input. */
    fun updateTitle(title: String) {
        localState.update {
            it.copy(
                title = title,
                dryRunResult = null,
                dryRunError = null,
            )
        }
    }

    /** Updates the test notification message body input. */
    fun updateMessage(message: String) {
        localState.update {
            it.copy(
                message = message,
                dryRunResult = null,
                dryRunError = null,
            )
        }
    }

    /** Toggles whether disabled rules are included during Dry Run evaluation. */
    fun setIncludeDisabledRules(include: Boolean) {
        localState.update {
            it.copy(
                includeDisabledRules = include,
                dryRunResult = null,
                dryRunError = null,
            )
        }
    }

    /** Clears transient dry-run and pipeline result banners. */
    fun clearResults() {
        localState.update {
            it.copy(
                dryRunResult = null,
                dryRunError = null,
                pipelineBanner = null,
            )
        }
    }

    /**
     * Evaluates parsing rules for the selected package using [NotificationRuleEngine.evaluateRules]
     * without recording a notification or posting to YNAB.
     */
    fun runDryRun() {
        val snapshot = uiState.value
        val packageName = snapshot.effectivePackageName
        if (packageName.isEmpty()) {
            localState.update {
                it.copy(
                    dryRunResult = null,
                    dryRunError = "Select a monitored app or enter a package name.",
                )
            }
            return
        }

        viewModelScope.launch {
            localState.update {
                it.copy(
                    isRunningDryRun = true,
                    dryRunError = null,
                    pipelineBanner = null,
                )
            }
            try {
                val rules = repository.getRulesForPackage(packageName)
                val input = RuleEvaluationInput(
                    packageName = packageName,
                    appName = snapshot.effectiveAppName,
                    title = snapshot.title,
                    message = snapshot.message,
                    timestampMillis = System.currentTimeMillis(),
                )
                val result = NotificationRuleEngine.evaluateRules(
                    input = input,
                    rules = rules,
                    includeDisabled = snapshot.includeDisabledRules,
                )
                localState.update {
                    it.copy(
                        dryRunResult = result,
                        dryRunError = null,
                    )
                }
            } finally {
                localState.update { it.copy(isRunningDryRun = false) }
            }
        }
    }

    /**
     * Submits a synthetic [NotificationPayload] to [NotificationProcessor.processIncomingNotification]
     * with `isTest = true` and `ignoreDuplicates = false`, reporting the resulting [ProcessOutcome]
     * both in-dialog and via [onOutcomeMessage].
     */
    fun sendToPipeline(onOutcomeMessage: (String) -> Unit) {
        val snapshot = uiState.value
        val packageName = snapshot.effectivePackageName
        if (packageName.isEmpty()) {
            val message = "Select a monitored app or enter a package name."
            localState.update {
                it.copy(pipelineBanner = PipelineOutcomeBanner(message = message, isError = true))
            }
            return
        }

        val now = System.currentTimeMillis()
        val payload = NotificationPayload(
            packageName = packageName,
            appName = snapshot.effectiveAppName,
            title = snapshot.title.takeIf { it.isNotBlank() },
            text = snapshot.message.takeIf { it.isNotBlank() },
            bigText = snapshot.message.takeIf { it.isNotBlank() },
            postTime = now,
            receivedAt = now,
        )

        viewModelScope.launch {
            localState.update {
                it.copy(
                    isSendingToPipeline = true,
                    pipelineBanner = null,
                )
            }
            try {
                val outcome = notificationProcessor.processIncomingNotification(
                    payload = payload,
                    notificationKey = null,
                    isTest = true,
                    ignoreDuplicates = false,
                )
                val banner = formatProcessOutcome(outcome)
                localState.update { it.copy(pipelineBanner = banner) }
                onOutcomeMessage(banner.message)
            } finally {
                localState.update { it.copy(isSendingToPipeline = false) }
            }
        }
    }

    private fun resolveTargetApp(
        apps: List<MonitoredAppEntity>,
        local: TestNotificationLocalState,
    ): Pair<String, String> {
        if (local.useCustomPackage) {
            val pkg = local.customPackageName.trim()
            return pkg to pkg
        }
        val explicit = local.selectedPackageName.takeIf { it.isNotBlank() }
        val matched = explicit?.let { pkg -> apps.firstOrNull { it.packageName == pkg } }
            ?: apps.firstOrNull { it.enabled }
            ?: apps.firstOrNull()
        return if (matched != null) {
            matched.packageName to matched.appName
        } else {
            "" to ""
        }
    }

    private fun formatProcessOutcome(outcome: ProcessOutcome): PipelineOutcomeBanner =
        when (outcome) {
            is ProcessOutcome.Scheduled -> {
                val formattedAmount = AmountParser.formatMilliunits(outcome.transaction.amountMilliunits)
                PipelineOutcomeBanner(
                    message = "Scheduled for YNAB import (#${outcome.notificationId}): " +
                        "${outcome.transaction.payeeName} ($formattedAmount)",
                    isError = false,
                )
            }

            is ProcessOutcome.Unmatched -> PipelineOutcomeBanner(
                message = "Recorded as Unmatched (#${outcome.notificationId}) — no enabled rule matched.",
                isError = false,
            )

            is ProcessOutcome.InvalidMatch -> PipelineOutcomeBanner(
                message = "Failed (#${outcome.notificationId}): ${outcome.reason}",
                isError = true,
            )

            is ProcessOutcome.Duplicate -> PipelineOutcomeBanner(
                message = "Recorded as Duplicate (#${outcome.notificationId}, duplicate of #${outcome.duplicateOfId}).",
                isError = false,
            )

            ProcessOutcome.IgnoredApp -> PipelineOutcomeBanner(
                message = "Ignored: app is not monitored.",
                isError = true,
            )

            ProcessOutcome.FilteredOut -> PipelineOutcomeBanner(
                message = "Filtered out by app notification filters.",
                isError = true,
            )

            is ProcessOutcome.NotFound -> PipelineOutcomeBanner(
                message = "Notification #${outcome.notificationId} was not found.",
                isError = true,
            )

            is ProcessOutcome.AlreadyImported -> PipelineOutcomeBanner(
                message = "Notification #${outcome.notificationId} was already imported.",
                isError = true,
            )
        }
}
