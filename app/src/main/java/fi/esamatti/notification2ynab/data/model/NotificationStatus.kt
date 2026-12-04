package fi.esamatti.notification2ynab.data.model

enum class NotificationStatus {
    UNMATCHED,
    PENDING,
    RETRYING,
    IMPORTED,
    DUPLICATE,
    FAILED,
}
