package fi.esamatti.notification2ynab.data.model

/**
 * Controls how a captured numeric amount is signed when converting to YNAB milliunits:
 * - [EXPENSE] negates the parsed value (positive -> outflow, negative -> inflow).
 * - [INFLOW] preserves the parsed sign (positive -> inflow, negative -> outflow).
 */
enum class TransactionDirection {
    EXPENSE,
    INFLOW,
}
