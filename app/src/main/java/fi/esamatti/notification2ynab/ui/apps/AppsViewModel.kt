package fi.esamatti.notification2ynab.ui.apps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.esamatti.notification2ynab.data.apps.InstalledAppInfo
import fi.esamatti.notification2ynab.data.apps.InstalledAppsProvider
import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.repository.AppRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Combined UI model for a single installed app row in [AppsScreen].
 *
 * @property app Installed application metadata and icon.
 * @property monitoredApp Persisted monitoring configuration, or `null` if never configured.
 * @property totalRuleCount Total number of parsing rules configured for this package.
 * @property enabledRuleCount Number of enabled parsing rules configured for this package.
 * @property recordedNotificationCount Total number of recorded notifications for this package.
 */
data class AppListItem(
    val app: InstalledAppInfo,
    val monitoredApp: MonitoredAppEntity?,
    val totalRuleCount: Int,
    val enabledRuleCount: Int,
    val recordedNotificationCount: Int,
) {
    /** Whether notification monitoring is currently enabled for this app. */
    val isEnabled: Boolean
        get() = monitoredApp?.enabled == true
}

/**
 * Immutable UI state rendered by [AppsScreen].
 */
data class AppsUiState(
    val items: List<AppListItem> = emptyList(),
    val searchQuery: String = "",
    val showEnabledOnly: Boolean = false,
    val showSystemApps: Boolean = false,
    val isLoading: Boolean = true,
)

/** Internal grouping of local filter controls for combining with repository flows. */
private data class AppsFilterState(
    val searchQuery: String = "",
    val showEnabledOnly: Boolean = false,
    val showSystemApps: Boolean = false,
    val isLoading: Boolean = true,
)

/**
 * ViewModel for the Apps tab, merging installed device apps with persisted monitoring settings,
 * parsing rule counts, and recorded notification counts.
 */
class AppsViewModel(
    private val installedAppsProvider: InstalledAppsProvider,
    private val repository: AppRepository,
) : ViewModel() {

    private val installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val searchQuery = MutableStateFlow("")
    private val showEnabledOnly = MutableStateFlow(false)
    private val showSystemApps = MutableStateFlow(false)
    private val isLoading = MutableStateFlow(true)

    private val filterState = combine(
        searchQuery,
        showEnabledOnly,
        showSystemApps,
        isLoading,
    ) { query, enabledOnly, systemApps, loading ->
        AppsFilterState(
            searchQuery = query,
            showEnabledOnly = enabledOnly,
            showSystemApps = systemApps,
            isLoading = loading,
        )
    }

    /** Reactive UI state combining installed apps, database metadata, and active filters. */
    val uiState: StateFlow<AppsUiState> = combine(
        installedApps,
        repository.observeMonitoredApps(),
        repository.observeRuleCountsByPackage(),
        repository.observeNotificationCountsByPackage(),
        filterState,
    ) { apps, monitoredApps, ruleCounts, notificationCounts, filters ->
        val monitoredByPackage = monitoredApps.associateBy { it.packageName }
        val ruleCountsByPackage = ruleCounts.associateBy { it.packageName }
        val notificationCountsByPackage = notificationCounts.associateBy { it.packageName }
        val query = filters.searchQuery.trim()

        val filteredItems = apps.asSequence()
            .map { app ->
                val monitored = monitoredByPackage[app.packageName]
                val rules = ruleCountsByPackage[app.packageName]
                val notifications = notificationCountsByPackage[app.packageName]
                AppListItem(
                    app = app,
                    monitoredApp = monitored,
                    totalRuleCount = rules?.totalCount ?: 0,
                    enabledRuleCount = rules?.enabledCount ?: 0,
                    recordedNotificationCount = notifications?.count ?: 0,
                )
            }
            .filter { item ->
                if (filters.showEnabledOnly && !item.isEnabled) {
                    return@filter false
                }
                if (!filters.showSystemApps &&
                    item.app.isSystemApp &&
                    !item.isEnabled &&
                    item.totalRuleCount == 0
                ) {
                    return@filter false
                }
                if (query.isNotEmpty()) {
                    val matchesName = item.app.appName.contains(query, ignoreCase = true)
                    val matchesPackage = item.app.packageName.contains(query, ignoreCase = true)
                    if (!matchesName && !matchesPackage) {
                        return@filter false
                    }
                }
                true
            }
            .sortedWith(
                compareByDescending<AppListItem> { it.isEnabled }
                    .thenByDescending { it.totalRuleCount > 0 }
                    .thenByDescending { it.recordedNotificationCount > 0 }
                    .thenBy { it.app.appName.lowercase() },
            )
            .toList()

        AppsUiState(
            items = filteredItems,
            searchQuery = filters.searchQuery,
            showEnabledOnly = filters.showEnabledOnly,
            showSystemApps = filters.showSystemApps,
            isLoading = filters.isLoading,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppsUiState(),
    )

    init {
        refreshApps()
    }

    /** Updates the free-text filter matching app names and package names. */
    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    /** Toggles whether the list shows only apps with notification monitoring enabled. */
    fun setShowEnabledOnly(enabled: Boolean) {
        showEnabledOnly.value = enabled
    }

    /** Toggles whether system apps (that are not already enabled or have rules) are displayed. */
    fun setShowSystemApps(enabled: Boolean) {
        showSystemApps.value = enabled
    }

    /** Reloads the list of installed applications from Android's `PackageManager`. */
    fun refreshApps() {
        viewModelScope.launch {
            isLoading.value = true
            try {
                installedApps.value = installedAppsProvider.getInstalledApps()
            } finally {
                isLoading.value = false
            }
        }
    }

    /** Enables or disables notification monitoring for [packageName]. */
    fun setAppEnabled(
        packageName: String,
        appName: String,
        enabled: Boolean,
    ) {
        viewModelScope.launch {
            repository.setMonitoredAppEnabled(
                packageName = packageName,
                appName = appName,
                enabled = enabled,
            )
        }
    }

    /** Updates per-app ongoing and group-summary notification filters for [packageName]. */
    fun updateAppFilters(
        packageName: String,
        ignoreOngoing: Boolean,
        ignoreGroupSummary: Boolean,
    ) {
        viewModelScope.launch {
            repository.updateMonitoredAppFilters(
                packageName = packageName,
                ignoreOngoing = ignoreOngoing,
                ignoreGroupSummary = ignoreGroupSummary,
            )
        }
    }
}
