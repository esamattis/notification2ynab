package fi.esamatti.notification2ynab.data.model

/**
 * Lifecycle state of a recorded notification through rule matching and YNAB import.
 */
enum class NotificationStatus {
    UNMATCHED,
    PENDING,
    RETRYING,
    IMPORTED,
    DUPLICATE,
    FAILED,
}
