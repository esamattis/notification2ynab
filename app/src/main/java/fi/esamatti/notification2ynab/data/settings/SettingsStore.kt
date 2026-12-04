package fi.esamatti.notification2ynab.data.settings

import fi.esamatti.notification2ynab.data.model.AppSettings
import kotlinx.coroutines.flow.StateFlow

/**
 * Reactive persistence abstraction for [AppSettings], allowing production encryption via
 * [EncryptedSettingsStore] and lightweight in-memory fakes in unit tests.
 */
interface SettingsStore {
    /** Observable stream of the latest [AppSettings]. */
    val settings: StateFlow<AppSettings>

    /** Returns the current [AppSettings] snapshot synchronously. */
    fun current(): AppSettings = settings.value

    /** Atomically transforms and persists [AppSettings]. */
    fun update(transform: (AppSettings) -> AppSettings)
}
