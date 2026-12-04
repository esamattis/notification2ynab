package fi.esamatti.notification2ynab.service

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process event bus bridging background import workers and [YnabNotificationListenerService].
 *
 * Exposes the listener's live connection state for UI status indicators and buffers status-bar
 * dismissal requests so workers can dismiss source notifications after a successful YNAB import.
 */
object NotificationDismissBus {
    private val _dismissRequests = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** Stream of Android `StatusBarNotification.key` values requested for dismissal. */
    val dismissRequests: SharedFlow<String> = _dismissRequests.asSharedFlow()

    private val _isListenerConnected = MutableStateFlow(false)

    /** Whether [YnabNotificationListenerService] is currently bound and connected to the system. */
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    /**
     * Enqueues a non-blocking dismissal request for [notificationKey].
     *
     * Drops silently if the buffer is full or the listener is disconnected.
     */
    fun requestDismiss(notificationKey: String) {
        _dismissRequests.tryEmit(notificationKey)
    }

    /** Updates the current connection state reported by [YnabNotificationListenerService]. */
    fun setConnected(connected: Boolean) {
        _isListenerConnected.value = connected
    }
}
