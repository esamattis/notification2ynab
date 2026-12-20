package fi.esamatti.notification2ynab.data.model

/**
 * Lifecycle state of a recorded notification through rule matching and YNAB import.
 *
 * [DELETED] marks a previously imported row whose YNAB transaction the user deleted from this
 * app. It is excluded from the account/amount/payee duplicate check and may be re-imported via
 * reprocessing, but a re-post under the same notification key and amount is still suppressed as
 * a duplicate so the source app cannot bring the deleted transaction back.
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
