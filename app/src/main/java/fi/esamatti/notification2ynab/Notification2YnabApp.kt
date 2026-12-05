package fi.esamatti.notification2ynab

import android.app.Application
import android.content.Context
import fi.esamatti.notification2ynab.data.apps.InstalledAppsProvider
import fi.esamatti.notification2ynab.data.backup.BackupManager
import fi.esamatti.notification2ynab.data.db.AppDatabase
import fi.esamatti.notification2ynab.data.repository.AppRepository
import fi.esamatti.notification2ynab.data.settings.EncryptedSettingsStore
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.domain.NotificationProcessor
import fi.esamatti.notification2ynab.domain.RepositoryNotificationStorage
import fi.esamatti.notification2ynab.domain.YnabTransactionDeleter
import fi.esamatti.notification2ynab.network.OkHttpYnabApiClient
import fi.esamatti.notification2ynab.network.YnabApiClient
import fi.esamatti.notification2ynab.service.AndroidFeedbackNotifier
import fi.esamatti.notification2ynab.service.FeedbackNotifier
import fi.esamatti.notification2ynab.worker.ImportScheduler
import fi.esamatti.notification2ynab.worker.WorkManagerImportScheduler

/**
 * Manual dependency container holding application-scoped singletons shared across
 * activities, ViewModels, [fi.esamatti.notification2ynab.service.YnabNotificationListenerService],
 * and [fi.esamatti.notification2ynab.worker.YnabImportWorker].
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    /** Room database storing monitored apps, parsing rules, recorded notifications, and cached accounts. */
    val database: AppDatabase by lazy { AppDatabase.create(appContext) }

    /** Repository facade over Room DAOs. */
    val repository: AppRepository by lazy { AppRepository(database) }

    /** Encrypted settings store holding the YNAB Personal Access Token and user preferences. */
    val settingsStore: SettingsStore by lazy { EncryptedSettingsStore(appContext) }

    /** Whole-app backup export and restore. */
    val backupManager: BackupManager by lazy {
        BackupManager(
            backupDao = database.backupDao(),
            settingsStore = settingsStore,
            appVersion = runCatching {
                appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
            }.getOrNull(),
        )
    }

    /** Provider for listing installed launchable apps on the device. */
    val installedAppsProvider: InstalledAppsProvider by lazy { InstalledAppsProvider(appContext) }

    /** HTTP client for the YNAB REST API v1. */
    val ynabApiClient: YnabApiClient by lazy { OkHttpYnabApiClient() }

    /** Local Android notification poster for import outcomes and Settings test notifications. */
    val feedbackNotifier: FeedbackNotifier by lazy {
        AndroidFeedbackNotifier(
            context = appContext,
            settingsStore = settingsStore,
        )
    }

    /** Deletes imported YNAB transactions from History and from import feedback notifications. */
    val ynabTransactionDeleter: YnabTransactionDeleter by lazy {
        YnabTransactionDeleter(
            storage = RepositoryNotificationStorage(repository),
            settingsStore = settingsStore,
            ynabApiClient = ynabApiClient,
            feedbackNotifier = feedbackNotifier,
        )
    }

    /** WorkManager scheduler for background YNAB transaction imports. */
    val importScheduler: ImportScheduler by lazy {
        WorkManagerImportScheduler(
            context = appContext,
            repository = repository,
        )
    }

    /** Shared notification processing pipeline for live, synthetic test, and reprocessed notifications. */
    val notificationProcessor: NotificationProcessor by lazy {
        NotificationProcessor(
            repository = repository,
            settingsStore = settingsStore,
            importScheduler = importScheduler,
            feedbackNotifier = feedbackNotifier,
        )
    }
}

/**
 * Application entry point owning the singleton [AppContainer].
 */
class Notification2YnabApp : Application() {
    /** Application-wide dependency container. */
    val container: AppContainer by lazy { AppContainer(this) }

    val database: AppDatabase get() = container.database
    val repository: AppRepository get() = container.repository
    val settingsStore: SettingsStore get() = container.settingsStore
    val installedAppsProvider: InstalledAppsProvider get() = container.installedAppsProvider
    val ynabApiClient: YnabApiClient get() = container.ynabApiClient
    val feedbackNotifier: FeedbackNotifier get() = container.feedbackNotifier
    val importScheduler: ImportScheduler get() = container.importScheduler
    val notificationProcessor: NotificationProcessor get() = container.notificationProcessor
}
