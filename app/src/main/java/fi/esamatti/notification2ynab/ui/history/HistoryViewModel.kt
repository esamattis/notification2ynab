package fi.esamatti.notification2ynab.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.renderCustomTransactionUrl
import fi.esamatti.notification2ynab.data.repository.AppRepository
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.domain.AiRulePromptBuilder
import fi.esamatti.notification2ynab.domain.AmountParser
import fi.esamatti.notification2ynab.domain.DeleteTransactionResult
import fi.esamatti.notification2ynab.domain.NotificationProcessor
import fi.esamatti.notification2ynab.domain.ProcessOutcome
import fi.esamatti.notification2ynab.domain.YnabTransactionDeleter
import fi.esamatti.notification2ynab.domain.effectiveMessage
import fi.esamatti.notification2ynab.worker.ImportScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Status filter chips available on [HistoryScreen].
 */
enum class HistoryFilter(val label: String) {
    ALL("All"),
    IMPORTED("Imported"),
    UNMATCHED("Unmatched"),
    FAILED("Failed"),
    DUPLICATE("Duplicate"),
    PENDING("Pending"),
    DELETED("Deleted");

    /** Returns `true` when [status] matches this filter chip. */
    fun matches(status: NotificationStatus): Boolean = when (this) {
        ALL -> true
        IMPORTED -> status == NotificationStatus.IMPORTED
        UNMATCHED -> status == NotificationStatus.UNMATCHED
        FAILED -> status == NotificationStatus.FAILED
        DUPLICATE -> status == NotificationStatus.DUPLICATE
        PENDING -> status == NotificationStatus.PENDING || status == NotificationStatus.RETRYING
        DELETED -> status == NotificationStatus.DELETED
    }
}

/**
 * One-shot clipboard event emitted when an AI rule-authoring prompt has been formatted for one or
 * more recorded notifications.
 *
 * @property requestId Monotonic ID matched against [HistoryViewModel.isPromptRequestActive] before
 *   writing to the clipboard so cancelled or superseded requests cannot overwrite the clipboard.
 */
data class AiPromptCopyEvent(
    val requestId: Long,
    val prompt: String,
    val notificationCount: Int,
)

/**
 * Immutable UI state rendered by [HistoryScreen].
 *
 * @property entries Recorded notifications matching the active [selectedFilter] and [searchQuery].
 * @property totalCount Total number of loaded recorded notifications before filtering.
 * @property pendingCount Count of notifications currently in `PENDING` or `RETRYING` state.
 * @property selectedFilter Active status filter chip.
 * @property searchQuery Current free-text search query.
 * @property customUrlTemplate Configured custom transaction URL template from settings.
 * @property ynabPlanId Active YNAB plan ID from settings.
 * @property retryingIds Notification IDs currently being reprocessed.
 * @property deletingIds Notification IDs whose YNAB transaction is currently being deleted.
 * @property isSelectionMode Whether multi-select mode for copying an AI prompt is active.
 * @property selectedIds Notification IDs currently selected in multi-select mode.
 * @property isGeneratingPrompt Whether an AI prompt is currently being assembled from DB state.
 */
data class HistoryUiState(
    val entries: List<RecordedNotificationEntity> = emptyList(),
    val totalCount: Int = 0,
    val pendingCount: Int = 0,
    val selectedFilter: HistoryFilter = HistoryFilter.ALL,
    val searchQuery: String = "",
    val customUrlTemplate: String = "",
    val ynabPlanId: String? = null,
    val retryingIds: Set<Long> = emptySet(),
    val deletingIds: Set<Long> = emptySet(),
    val isSelectionMode: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val isGeneratingPrompt: Boolean = false,
)

/** Internal multi-select and prompt-generation UI state bundled for reactive combination. */
private data class HistorySelectionState(
    val isSelectionMode: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val isGeneratingPrompt: Boolean = false,
)

/**
 * ViewModel for the History tab exposing filtered recorded notifications, retry/reprocess
 * controls, custom web-app URL rendering, YNAB transaction deletion, and single-entry deletion.
 */
class HistoryViewModel(
    private val repository: AppRepository,
    private val settingsStore: SettingsStore,
    private val notificationProcessor: NotificationProcessor,
    private val importScheduler: ImportScheduler,
    private val transactionDeleter: YnabTransactionDeleter,
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(HistoryFilter.ALL)
    private val searchQuery = MutableStateFlow("")
    private val retryingIds = MutableStateFlow<Set<Long>>(emptySet())
    private val deletingIds = MutableStateFlow<Set<Long>>(emptySet())
    private val selectionState = MutableStateFlow(HistorySelectionState())
    private var promptJob: Job? = null
    private var nextPromptRequestId: Long = 0L
    private var activePromptRequestId: Long? = null
    private var loadedNotificationIds: Set<Long> = emptySet()
    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val _copyPromptEvents = MutableSharedFlow<AiPromptCopyEvent>(extraBufferCapacity = 4)

    /** One-shot user-facing status messages to display in a snackbar. */
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    /** One-shot formatted AI rule prompts to place on the system clipboard. */
    val copyPromptEvents: SharedFlow<AiPromptCopyEvent> = _copyPromptEvents.asSharedFlow()

    private val filterAndRetryFlow = combine(
        selectedFilter,
        searchQuery,
        retryingIds,
        deletingIds,
        selectionState,
    ) { filter, query, retrying, deleting, selection ->
        FilterAndSelection(
            filter = filter,
            query = query,
            retryingIds = retrying,
            deletingIds = deleting,
            selection = selection,
        )
    }

    /** Reactive UI state combining recorded notifications, settings, filters, and selection. */
    val uiState: StateFlow<HistoryUiState> = combine(
        repository.observeRecentNotifications(limit = HISTORY_LIMIT),
        settingsStore.settings,
        filterAndRetryFlow,
    ) { notifications, settings, controls ->
        val normalizedQuery = controls.query.trim().lowercase()
        val filtered = notifications.filter { entry ->
            if (!controls.filter.matches(entry.status)) return@filter false
            if (normalizedQuery.isEmpty()) return@filter true
            entry.matchesQuery(normalizedQuery)
        }

        val loadedIds = notifications.mapTo(HashSet(notifications.size)) { it.id }
        loadedNotificationIds = loadedIds
        val activeSelectedIds = controls.selection.selectedIds.filterTo(LinkedHashSet()) { it in loadedIds }

        val pendingCount = notifications.count {
            it.status == NotificationStatus.PENDING || it.status == NotificationStatus.RETRYING
        }

        HistoryUiState(
            entries = filtered,
            totalCount = notifications.size,
            pendingCount = pendingCount,
            selectedFilter = controls.filter,
            searchQuery = controls.query,
            customUrlTemplate = settings.customUrlTemplate,
            ynabPlanId = settings.ynabPlanId,
            retryingIds = controls.retryingIds,
            deletingIds = controls.deletingIds,
            isSelectionMode = controls.selection.isSelectionMode,
            selectedIds = activeSelectedIds,
            isGeneratingPrompt = controls.selection.isGeneratingPrompt,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HistoryUiState(),
    )

    /** Updates the active [HistoryFilter] chip. */
    fun selectFilter(filter: HistoryFilter) {
        selectedFilter.value = filter
    }

    /** Updates the free-text search query. */
    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    /** Enters multi-select mode for copying an AI rule-authoring prompt. */
    fun enterSelectionMode() {
        selectionState.update { current ->
            current.copy(isSelectionMode = true)
        }
    }

    /** Exits multi-select mode, cancels any in-flight or queued prompt copy, and clears selection. */
    fun exitSelectionMode() {
        invalidatePendingPrompt()
        selectionState.value = HistorySelectionState()
    }

    /**
     * Toggles selection state for [notificationId] while in multi-select mode, invalidating any
     * in-flight or queued prompt copy so stale selections are never written to the clipboard.
     */
    fun toggleSelection(notificationId: Long) {
        invalidatePendingPrompt()
        selectionState.update { current ->
            val updated = if (notificationId in current.selectedIds) {
                current.selectedIds - notificationId
            } else {
                current.selectedIds + notificationId
            }
            current.copy(
                isSelectionMode = true,
                selectedIds = updated,
            )
        }
    }

    /** Selects all notifications currently visible under the active search and status filter. */
    fun selectAllVisible() {
        val visibleIds = uiState.value.entries.map { it.id }
        if (visibleIds.isEmpty()) return
        invalidatePendingPrompt()
        selectionState.update { current ->
            current.copy(
                isSelectionMode = true,
                selectedIds = current.selectedIds + visibleIds,
            )
        }
    }

    /** Clears all selected notifications while remaining in multi-select mode. */
    fun clearSelection() {
        invalidatePendingPrompt()
        selectionState.update { current ->
            current.copy(selectedIds = emptySet())
        }
    }

    /** Returns `true` if [requestId] is still the latest uncancelled prompt copy request. */
    fun isPromptRequestActive(requestId: Long): Boolean = activePromptRequestId == requestId

    /**
     * Completes a prompt clipboard write for [requestId], exiting selection mode only if
     * [requestId] is still active and [succeeded] is `true`.
     */
    fun onPromptCopyFinished(requestId: Long, succeeded: Boolean) {
        if (activePromptRequestId != requestId) return
        activePromptRequestId = null
        if (succeeded) {
            exitSelectionMode()
        }
    }

    /**
     * Assembles a preformatted AI rule-authoring prompt for all currently selected notifications
     * (including existing rules for their apps and open YNAB account names) and emits it on
     * [copyPromptEvents]. Selection stays active until the UI confirms the clipboard write.
     */
    fun copyAiPromptForSelected() {
        val currentLoadedIds = loadedNotificationIds
        val ids = selectionState.value.selectedIds.filter { it in currentLoadedIds }
        if (ids.isEmpty()) {
            _snackbarMessages.tryEmit("Select at least one notification first.")
            return
        }
        if (promptJob?.isActive == true) return

        val requestId = ++nextPromptRequestId
        activePromptRequestId = requestId
        selectionState.update { it.copy(isGeneratingPrompt = true) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val entries = ids.mapNotNull { repository.getNotificationById(it) }
                if (activePromptRequestId != requestId) return@launch
                if (entries.isEmpty()) {
                    activePromptRequestId = null
                    _snackbarMessages.tryEmit("Selected notifications are no longer available.")
                    return@launch
                }
                val packages = entries.map { it.packageName }.distinct()
                val existingRules = packages.flatMap { pkg -> repository.getRulesForPackage(pkg) }
                val planId = settingsStore.current().ynabPlanId
                val openAccounts = if (planId.isNullOrBlank()) {
                    emptyList()
                } else {
                    repository.getYnabAccounts(planId).filter { !it.closed }
                }
                val prompt = AiRulePromptBuilder.buildPrompt(
                    notifications = entries,
                    existingRules = existingRules,
                    openYnabAccounts = openAccounts,
                )
                if (activePromptRequestId != requestId) return@launch
                _copyPromptEvents.tryEmit(
                    AiPromptCopyEvent(
                        requestId = requestId,
                        prompt = prompt,
                        notificationCount = entries.size,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (activePromptRequestId == requestId) {
                    activePromptRequestId = null
                }
                _snackbarMessages.tryEmit(e.message ?: "Failed to build AI prompt.")
            } finally {
                if (promptJob === coroutineContext[Job]) {
                    promptJob = null
                    selectionState.update { it.copy(isGeneratingPrompt = false) }
                }
            }
        }
        promptJob = job
        job.start()
    }

    private fun invalidatePendingPrompt() {
        promptJob?.cancel()
        promptJob = null
        activePromptRequestId = null
        selectionState.update { it.copy(isGeneratingPrompt = false) }
    }

    /**
     * Re-evaluates enabled rules against the recorded notification [notificationId] and
     * re-schedules YNAB import if matched, emitting a snackbar summary of the outcome.
     */
    fun retryNotification(notificationId: Long) {
        if (notificationId in retryingIds.value) return
        retryingIds.update { it + notificationId }

        viewModelScope.launch {
            try {
                val message = when (val outcome = notificationProcessor.reprocessNotification(notificationId)) {
                    is ProcessOutcome.Scheduled -> {
                        val amount = AmountParser.formatMilliunits(outcome.transaction.amountMilliunits)
                        "Re-queued ${outcome.transaction.payeeName} ($amount) for YNAB import."
                    }
                    is ProcessOutcome.Unmatched -> "No enabled rule matched this notification."
                    is ProcessOutcome.InvalidMatch -> "Rule match invalid: ${outcome.reason}"
                    is ProcessOutcome.Duplicate -> "Marked as duplicate of #${outcome.duplicateOfId}."
                    is ProcessOutcome.NotFound -> "Notification no longer exists."
                    is ProcessOutcome.AlreadyImported -> "Already imported to YNAB; not re-queued."
                    ProcessOutcome.IgnoredApp, ProcessOutcome.FilteredOut -> "Notification was ignored."
                }
                _snackbarMessages.tryEmit(message)
            } catch (e: Exception) {
                _snackbarMessages.tryEmit(e.message ?: "Failed to retry notification.")
            } finally {
                retryingIds.update { it - notificationId }
            }
        }
    }

    /** Re-enqueues all `PENDING` and `RETRYING` notifications for immediate background import. */
    fun retryAllPending() {
        importScheduler.retryAllPending()
        _snackbarMessages.tryEmit("Re-queued pending imports.")
    }

    /**
     * Shows [notificationId] regardless of the active filter and search, so an entry opened from a
     * feedback notification is always visible, and leaves multi-select mode.
     */
    fun revealEntry(notificationId: Long) {
        if (uiState.value.entries.any { it.id == notificationId }) return
        selectedFilter.value = HistoryFilter.ALL
        searchQuery.value = ""
        exitSelectionMode()
    }

    /**
     * Deletes the YNAB transaction imported for [notificationId] and marks the row `DELETED`,
     * emitting a snackbar with the outcome. The local history entry is kept.
     */
    fun deleteFromYnab(notificationId: Long) {
        if (notificationId in deletingIds.value) return
        deletingIds.update { it + notificationId }

        viewModelScope.launch {
            try {
                val message = when (val result = transactionDeleter.deleteImportedTransaction(notificationId)) {
                    DeleteTransactionResult.Deleted -> "Deleted transaction from YNAB."
                    is DeleteTransactionResult.Failed -> result.message
                }
                _snackbarMessages.tryEmit(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _snackbarMessages.tryEmit(e.message ?: "Failed to delete transaction from YNAB.")
            } finally {
                deletingIds.update { it - notificationId }
            }
        }
    }

    /** Deletes a single recorded notification row by [notificationId]. */
    fun deleteNotification(notificationId: Long) {
        viewModelScope.launch {
            repository.deleteNotification(notificationId)
            _snackbarMessages.tryEmit("Deleted history entry.")
        }
    }

    /**
     * Renders the configured custom web-app transaction URL for [entry], or returns `null` if
     * no YNAB transaction ID is recorded or the custom URL template is blank/invalid.
     */
    fun renderTransactionUrl(entry: RecordedNotificationEntity): String? {
        if (entry.status == NotificationStatus.DELETED) return null
        val txId = entry.ynabTransactionId?.takeIf { it.isNotBlank() } ?: return null
        val settings = settingsStore.current()
        return renderCustomTransactionUrl(
            template = settings.customUrlTemplate,
            transactionId = txId,
            accountId = entry.ynabAccountId,
            planId = settings.ynabPlanId,
        )
    }

    private fun RecordedNotificationEntity.matchesQuery(normalizedQuery: String): Boolean {
        return appName.lowercase().contains(normalizedQuery) ||
            packageName.lowercase().contains(normalizedQuery) ||
            title.orEmpty().lowercase().contains(normalizedQuery) ||
            effectiveMessage().lowercase().contains(normalizedQuery) ||
            parsedPayee.orEmpty().lowercase().contains(normalizedQuery) ||
            parsedMemo.orEmpty().lowercase().contains(normalizedQuery) ||
            matchedRuleName.orEmpty().lowercase().contains(normalizedQuery) ||
            ynabAccountName.orEmpty().lowercase().contains(normalizedQuery) ||
            ynabCategoryName.orEmpty().lowercase().contains(normalizedQuery) ||
            errorMessage.orEmpty().lowercase().contains(normalizedQuery)
    }

    private data class FilterAndSelection(
        val filter: HistoryFilter,
        val query: String,
        val retryingIds: Set<Long>,
        val deletingIds: Set<Long>,
        val selection: HistorySelectionState,
    )

    companion object {
        private const val HISTORY_LIMIT = 500
    }
}
