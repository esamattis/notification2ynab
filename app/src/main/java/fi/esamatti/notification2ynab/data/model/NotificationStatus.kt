package fi.esamatti.notification2ynab.data.model

/**
 * Lifecycle state of a recorded notification through rule matching and YNAB import.
 *
 * [DELETED] marks a previously imported row whose YNAB transaction the user deleted from this
 * app. It is excluded from duplicate detection and may be re-imported via reprocessing.
 */
enum class NotificationStatus {
    UNMATCHED,
    PENDING,
    RETRYING,
    IMPORTED,
    DUPLICATE,
    FAILED,
    DELETED,
}
