package fi.esamatti.notification2ynab.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import fi.esamatti.notification2ynab.AppContainer
import fi.esamatti.notification2ynab.ui.apps.AppsViewModel
import fi.esamatti.notification2ynab.ui.settings.SettingsViewModel
import fi.esamatti.notification2ynab.ui.testnotification.TestNotificationViewModel

/**
 * [ViewModelProvider.Factory] wiring application-scoped dependencies from [AppContainer]
 * into screen and dialog ViewModels.
 */
class AppViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(AppsViewModel::class.java) -> {
            AppsViewModel(
                installedAppsProvider = container.installedAppsProvider,
                repository = container.repository,
            ) as T
        }

        modelClass.isAssignableFrom(SettingsViewModel::class.java) -> {
            SettingsViewModel(
                settingsStore = container.settingsStore,
                repository = container.repository,
                ynabApiClient = container.ynabApiClient,
                feedbackNotifier = container.feedbackNotifier,
            ) as T
        }

        modelClass.isAssignableFrom(TestNotificationViewModel::class.java) -> {
            TestNotificationViewModel(
                repository = container.repository,
                notificationProcessor = container.notificationProcessor,
            ) as T
        }

        // Extension point: Stage 6 registers RulesViewModel and HistoryViewModel here.

        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
