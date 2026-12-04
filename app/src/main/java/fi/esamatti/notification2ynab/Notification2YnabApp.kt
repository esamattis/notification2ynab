package fi.esamatti.notification2ynab

import android.app.Application
import fi.esamatti.notification2ynab.data.apps.InstalledAppsProvider
import fi.esamatti.notification2ynab.data.db.AppDatabase
import fi.esamatti.notification2ynab.data.repository.AppRepository
import fi.esamatti.notification2ynab.data.settings.EncryptedSettingsStore
import fi.esamatti.notification2ynab.data.settings.SettingsStore

class Notification2YnabApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val repository: AppRepository by lazy { AppRepository(database) }
    val settingsStore: SettingsStore by lazy { EncryptedSettingsStore(this) }
    val installedAppsProvider: InstalledAppsProvider by lazy { InstalledAppsProvider(this) }
}
