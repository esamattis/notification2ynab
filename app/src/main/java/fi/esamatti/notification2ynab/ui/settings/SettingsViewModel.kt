package fi.esamatti.notification2ynab.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.esamatti.notification2ynab.data.backup.BackupManager
import fi.esamatti.notification2ynab.data.backup.InvalidBackupException
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.AppSettings
import fi.esamatti.notification2ynab.data.model.renderCustomTransactionUrl
import fi.esamatti.notification2ynab.data.repository.AppRepository
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.network.YnabApiClient
import fi.esamatti.notification2ynab.network.YnabApiResult
import fi.esamatti.notification2ynab.network.YnabPlan
import fi.esamatti.notification2ynab.service.FeedbackNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Immutable UI state rendered by [SettingsScreen].
 *
 * @property tokenInput Editable YNAB Personal Access Token text field value.
 * @property ynabPlanId Currently selected YNAB plan (budget) ID, if any.
 * @property ynabPlanName Display name of the currently selected YNAB plan, if any.
 * @property availablePlans Plans fetched from YNAB during the current session.
 * @property openAccounts Cached open accounts for [ynabPlanId].
 * @property lastAccountsSyncAt Epoch milliseconds when accounts were last synced, or `null`.
 * @property duplicateWindowSeconds Persisted duplicate suppression window in seconds (`0` disables).
 * @property duplicateWindowInput Editable numeric text field for [duplicateWindowSeconds].
 * @property feedbackNotificationsEnabled Whether local import feedback notifications are enabled.
 * @property customUrlTemplate Persisted custom transaction URL template.
 * @property isCustomUrlValid `true` when [customUrlTemplate] is blank or renders to a valid HTTP(S) URL.
 * @property isTestingConnection Whether a "Save & Test Connection" request is in flight.
 * @property isRefreshingAccounts Whether an account sync request is in flight.
 * @property isClearingHistory Whether a history clear operation is in flight.
 * @property isBackupInProgress Whether a backup export or import is in flight.
 * @property connectionError Latest redacted YNAB connection or sync error message, if any.
 * @property connectionSuccess Latest YNAB connection or sync status message, if any.
 */
data class SettingsUiState(
    val tokenInput: String = "",
    val ynabPlanId: String? = null,
    val ynabPlanName: String? = null,
    val availablePlans: List<YnabPlan> = emptyList(),
    val openAccounts: List<YnabAccountEntity> = emptyList(),
    val lastAccountsSyncAt: Long? = null,
    val duplicateWindowSeconds: Int = AppSettings.DEFAULT_DUPLICATE_WINDOW_SECONDS,
    val duplicateWindowInput: String = AppSettings.DEFAULT_DUPLICATE_WINDOW_SECONDS.toString(),
    val feedbackNotificationsEnabled: Boolean = true,
    val customUrlTemplate: String = "",
    val isCustomUrlValid: Boolean = true,
    val isTestingConnection: Boolean = false,
    val isRefreshingAccounts: Boolean = false,
    val isClearingHistory: Boolean = false,
    val isBackupInProgress: Boolean = false,
    val connectionError: String? = null,
    val connectionSuccess: String? = null,
)

/** Transient UI state owned by [SettingsViewModel] outside persisted [AppSettings]. */
private data class SettingsLocalState(
    val tokenInput: String,
    val duplicateWindowInput: String,
    val availablePlans: List<YnabPlan> = emptyList(),
    val isTestingConnection: Boolean = false,
    val isRefreshingAccounts: Boolean = false,
    val isClearingHistory: Boolean = false,
    val isBackupInProgress: Boolean = false,
    val connectionError: String? = null,
    val connectionSuccess: String? = null,
)

/**
 * ViewModel for the Settings tab managing YNAB credentials, plan/account sync,
 * duplicate suppression settings, feedback notification configuration, history clearing, and
 * backup export/import.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val settingsStore: SettingsStore,
    private val repository: AppRepository,
    private val ynabApiClient: YnabApiClient,
    private val feedbackNotifier: FeedbackNotifier,
    private val backupManager: BackupManager,
) : ViewModel() {

    private val localState = MutableStateFlow(
        SettingsLocalState(
            tokenInput = settingsStore.current().ynabApiToken,
            duplicateWindowInput = settingsStore.current().duplicateWindowSeconds.toString(),
        ),
    )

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

    /** Reactive UI state combining persisted [AppSettings], cached open accounts, and transient status. */
    val uiState: StateFlow<SettingsUiState> = combine(
        settingsStore.settings,
        openAccountsFlow,
        localState,
    ) { settings, openAccounts, local ->
        val customUrl = settings.customUrlTemplate
        val isUrlValid = customUrl.isBlank() || renderCustomTransactionUrl(
            template = customUrl,
            transactionId = "sample-transaction-id",
            accountId = "sample-account-id",
            planId = settings.ynabPlanId ?: "sample-plan-id",
        ) != null

        SettingsUiState(
            tokenInput = local.tokenInput,
            ynabPlanId = settings.ynabPlanId,
            ynabPlanName = settings.ynabPlanName,
            availablePlans = local.availablePlans,
            openAccounts = openAccounts,
            lastAccountsSyncAt = settings.lastAccountsSyncAt,
            duplicateWindowSeconds = settings.duplicateWindowSeconds,
            duplicateWindowInput = local.duplicateWindowInput,
            feedbackNotificationsEnabled = settings.feedbackNotificationsEnabled,
            customUrlTemplate = customUrl,
            isCustomUrlValid = isUrlValid,
            isTestingConnection = local.isTestingConnection,
            isRefreshingAccounts = local.isRefreshingAccounts,
            isClearingHistory = local.isClearingHistory,
            isBackupInProgress = local.isBackupInProgress,
            connectionError = local.connectionError,
            connectionSuccess = local.connectionSuccess,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            tokenInput = settingsStore.current().ynabApiToken,
            duplicateWindowSeconds = settingsStore.current().duplicateWindowSeconds,
            duplicateWindowInput = settingsStore.current().duplicateWindowSeconds.toString(),
        ),
    )

    /** Updates the editable YNAB Personal Access Token field without immediately calling the API. */
    fun updateTokenInput(token: String) {
        localState.update {
            it.copy(
                tokenInput = token,
                connectionError = null,
            )
        }
    }

    /**
     * Persists the entered YNAB Personal Access Token, verifies it via `GET /plans`,
     * auto-selects a plan if none is active, and syncs open accounts for the active plan.
     */
    fun saveAndTestConnection() {
        val trimmedToken = localState.value.tokenInput.trim()
        if (trimmedToken.isEmpty()) {
            localState.update {
                it.copy(
                    connectionError = "Enter a YNAB Personal Access Token first.",
                    connectionSuccess = null,
                )
            }
            return
        }

        settingsStore.update { it.copy(ynabApiToken = trimmedToken) }

        viewModelScope.launch {
            localState.update {
                it.copy(
                    tokenInput = trimmedToken,
                    isTestingConnection = true,
                    connectionError = null,
                    connectionSuccess = null,
                )
            }
            try {
                when (val plansResult = ynabApiClient.getPlans(trimmedToken)) {
                    is YnabApiResult.Failure -> {
                        localState.update {
                            it.copy(
                                connectionError = plansResult.error.message,
                                connectionSuccess = null,
                            )
                        }
                    }

                    is YnabApiResult.Success -> {
                        val plans = plansResult.value
                        val currentPlanId = settingsStore.current().ynabPlanId
                        val selectedPlan = plans.firstOrNull { it.id == currentPlanId }
                            ?: plans.firstOrNull()

                        localState.update { it.copy(availablePlans = plans) }

                        if (selectedPlan == null) {
                            settingsStore.update {
                                it.copy(ynabPlanId = null, ynabPlanName = null)
                            }
                            localState.update {
                                it.copy(
                                    connectionSuccess = "Connected to YNAB, but no budgets were found.",
                                )
                            }
                            return@launch
                        }

                        settingsStore.update {
                            it.copy(
                                ynabPlanId = selectedPlan.id,
                                ynabPlanName = selectedPlan.name,
                            )
                        }

                        syncAccountsInternal(
                            accessToken = trimmedToken,
                            planId = selectedPlan.id,
                            planName = selectedPlan.name,
                        )
                    }
                }
            } finally {
                localState.update { it.copy(isTestingConnection = false) }
            }
        }
    }

    /** Selects [plan] as the active YNAB plan and refreshes its cached accounts. */
    fun selectPlan(plan: YnabPlan) {
        settingsStore.update {
            it.copy(
                ynabPlanId = plan.id,
                ynabPlanName = plan.name,
            )
        }
        val token = localState.value.tokenInput.trim().ifBlank { settingsStore.current().ynabApiToken.trim() }
        if (token.isEmpty()) return

        viewModelScope.launch {
            localState.update {
                it.copy(
                    isRefreshingAccounts = true,
                    connectionError = null,
                    connectionSuccess = null,
                )
            }
            try {
                syncAccountsInternal(
                    accessToken = token,
                    planId = plan.id,
                    planName = plan.name,
                )
            } finally {
                localState.update { it.copy(isRefreshingAccounts = false) }
            }
        }
    }

    /** Refreshes cached YNAB accounts for the currently selected plan. */
    fun refreshAccounts() {
        val settings = settingsStore.current()
        val token = localState.value.tokenInput.trim().ifBlank { settings.ynabApiToken.trim() }
        val planId = settings.ynabPlanId
        val planName = settings.ynabPlanName ?: "selected plan"

        if (token.isEmpty()) {
            localState.update {
                it.copy(
                    connectionError = "Enter and save a YNAB Personal Access Token first.",
                    connectionSuccess = null,
                )
            }
            return
        }
        if (planId.isNullOrBlank()) {
            localState.update {
                it.copy(
                    connectionError = "Test your connection and select a plan before refreshing accounts.",
                    connectionSuccess = null,
                )
            }
            return
        }

        if (token != settings.ynabApiToken) {
            settingsStore.update { it.copy(ynabApiToken = token) }
        }

        viewModelScope.launch {
            localState.update {
                it.copy(
                    isRefreshingAccounts = true,
                    connectionError = null,
                    connectionSuccess = null,
                )
            }
            try {
                syncAccountsInternal(
                    accessToken = token,
                    planId = planId,
                    planName = planName,
                )
            } finally {
                localState.update { it.copy(isRefreshingAccounts = false) }
            }
        }
    }

    /** Sets the duplicate suppression window directly (e.g., from a preset chip). */
    fun setDuplicateWindowSeconds(seconds: Int) {
        val clamped = seconds.coerceAtLeast(0)
        settingsStore.update { it.copy(duplicateWindowSeconds = clamped) }
        localState.update { it.copy(duplicateWindowInput = clamped.toString()) }
    }

    /** Updates the duplicate suppression window from numeric text input, ignoring non-digit characters. */
    fun updateDuplicateWindowInput(raw: String) {
        val digitsOnly = raw.filter { it.isDigit() }.take(6)
        localState.update { it.copy(duplicateWindowInput = digitsOnly) }
        val parsed = digitsOnly.toIntOrNull()
        if (parsed != null) {
            settingsStore.update { it.copy(duplicateWindowSeconds = parsed) }
        }
    }

    /** Enables or disables local Android feedback notifications for import outcomes. */
    fun setFeedbackNotificationsEnabled(enabled: Boolean) {
        settingsStore.update { it.copy(feedbackNotificationsEnabled = enabled) }
    }

    /** Persists the user's custom transaction URL template. */
    fun updateCustomUrlTemplate(template: String) {
        settingsStore.update { it.copy(customUrlTemplate = template) }
    }

    /**
     * Sends a sample feedback notification using the current [AppSettings.customUrlTemplate].
     *
     * Returns `true` if posted, or `false` if notification permission is missing.
     */
    fun sendTestFeedbackNotification(): Boolean =
        feedbackNotifier.sendTestFeedbackNotification(settingsStore.current().customUrlTemplate)

    /** Deletes all recorded notifications from local Room storage and invokes [onComplete]. */
    fun clearRecordedHistory(onComplete: () -> Unit) {
        viewModelScope.launch {
            localState.update { it.copy(isClearingHistory = true) }
            try {
                repository.clearNotifications()
                onComplete()
            } finally {
                localState.update { it.copy(isClearingHistory = false) }
            }
        }
    }

    /**
     * Exports a backup and writes it with [write], which runs on the IO dispatcher.
     * [onResult] receives a user-facing status message.
     */
    fun exportBackup(write: (String) -> Unit, onResult: (String) -> Unit) {
        runBackupOperation(onResult) {
            val json = backupManager.export()
            withContext(Dispatchers.IO) { write(json) }
            "Backup exported. It does not include your YNAB token."
        }
    }

    /**
     * Reads backup JSON with [read] (on the IO dispatcher) and replaces all app data with it.
     * [onResult] receives a user-facing status message.
     */
    fun importBackup(read: () -> String, onResult: (String) -> Unit) {
        runBackupOperation(onResult) {
            val json = withContext(Dispatchers.IO) { read() }
            val summary = backupManager.import(json)
            // Reload the duplicate window text field from the restored settings.
            localState.update {
                it.copy(duplicateWindowInput = settingsStore.current().duplicateWindowSeconds.toString())
            }
            "Imported ${summary.monitoredApps} apps, ${summary.parsingRules} rules and " +
                "${summary.recordedNotifications} recorded notifications."
        }
    }

    private fun runBackupOperation(onResult: (String) -> Unit, block: suspend () -> String) {
        if (localState.value.isBackupInProgress) return
        viewModelScope.launch {
            localState.update { it.copy(isBackupInProgress = true) }
            val message = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: InvalidBackupException) {
                e.message ?: "Invalid backup file."
            } catch (e: Exception) {
                // Backups never contain the token, so the message cannot leak it.
                "Backup failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                localState.update { it.copy(isBackupInProgress = false) }
            }
            onResult(message)
        }
    }

    private suspend fun syncAccountsInternal(
        accessToken: String,
        planId: String,
        planName: String,
    ) {
        when (val accountsResult = ynabApiClient.getAccounts(accessToken, planId)) {
            is YnabApiResult.Failure -> {
                localState.update {
                    it.copy(
                        connectionError = accountsResult.error.message,
                        connectionSuccess = null,
                    )
                }
            }

            is YnabApiResult.Success -> {
                val now = System.currentTimeMillis()
                val entities = accountsResult.value.map { dto ->
                    YnabAccountEntity(
                        id = dto.id,
                        planId = planId,
                        name = dto.name,
                        type = dto.type,
                        onBudget = dto.onBudget,
                        closed = dto.closed,
                        updatedAt = now,
                    )
                }
                repository.replaceYnabAccountsForPlan(planId = planId, accounts = entities)
                settingsStore.update { it.copy(lastAccountsSyncAt = now) }

                val openCount = entities.count { !it.closed }
                localState.update {
                    it.copy(
                        connectionError = null,
                        connectionSuccess = "Connected to \"$planName\" · $openCount open accounts synced.",
                    )
                }
            }
        }
    }
}
