package fi.esamatti.notification2ynab.data.settings

import fi.esamatti.notification2ynab.data.model.AppSettings
import kotlinx.coroutines.flow.StateFlow

interface SettingsStore {
    val settings: StateFlow<AppSettings>

    fun current(): AppSettings = settings.value

    fun update(transform: (AppSettings) -> AppSettings)
}
