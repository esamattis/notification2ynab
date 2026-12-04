package fi.esamatti.notification2ynab.network

import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Summary of a YNAB plan (budget) returned by `GET /plans`.
 */
data class YnabPlan(
    val id: String,
    val name: String,
)

/**
 * Non-deleted YNAB account returned by `GET /plans/{plan_id}/accounts`.
 */
data class YnabAccountDto(
    val id: String,
    val name: String,
    val type: String,
    val onBudget: Boolean,
    val closed: Boolean,
)

/**
 * Domain request payload for creating a single YNAB transaction via
 * `POST /plans/{plan_id}/transactions`.
 *
 * Defaults to `cleared = "uncleared"` and `approved = false` per app conventions.
 */
data class CreateYnabTransactionRequest(
    val accountId: String,
    val date: String,
    val amountMilliunits: Long,
    val payeeName: String,
    val memo: String?,
    val flagColor: YnabFlagColor?,
    val cleared: String = "uncleared",
    val approved: Boolean = false,
)

/**
 * Transaction details returned by YNAB after a successful `POST /plans/{plan_id}/transactions`.
 */
data class YnabCreatedTransaction(
    val id: String,
    val accountId: String,
    val accountName: String,
    val date: String,
    val amountMilliunits: Long,
    val payeeName: String?,
    val memo: String?,
    val flagColor: String?,
    /**
     * Category name YNAB assigned to the transaction. We never send a category, so this is
     * whatever YNAB auto-assigned (typically the payee's last-used category); `null` when
     * YNAB left it uncategorized or omitted the field.
     */
    val categoryName: String? = null,
)

/**
 * Categorized failure returned by [YnabApiClient] with retry guidance for WorkManager callers.
 *
 * All [message] strings are guaranteed to have the YNAB Personal Access Token and any
 * `Bearer <token>` header values redacted.
 */
sealed class YnabApiError {
    /** Human-readable, token-redacted error description. */
    abstract val message: String

    /** HTTP status code when the server responded, or `null` for transport/local failures. */
    abstract val httpStatusCode: Int?

    /** Whether callers (such as background sync workers) should retry the request later. */
    abstract val shouldRetry: Boolean

    /** Authentication or authorization failure (HTTP 401 or 403); non-retryable. */
    data class Unauthorized(
        override val message: String,
        override val httpStatusCode: Int? = null,
    ) : YnabApiError() {
        override val shouldRetry: Boolean = false
    }

    /** YNAB API rate limit exceeded (HTTP 429); safe to retry with backoff. */
    data class RateLimited(
        override val message: String,
        override val httpStatusCode: Int? = 429,
    ) : YnabApiError() {
        override val shouldRetry: Boolean = true
    }

    /** Upstream YNAB server error (HTTP 5xx); safe to retry with backoff. */
    data class ServerError(
        override val message: String,
        override val httpStatusCode: Int? = null,
    ) : YnabApiError() {
        override val shouldRetry: Boolean = true
    }

    /** Transport-level connectivity or timeout failure; safe to retry with backoff. */
    data class NetworkError(
        override val message: String,
    ) : YnabApiError() {
        override val httpStatusCode: Int? = null
        override val shouldRetry: Boolean = true
    }

    /** Non-auth client error (other HTTP 4xx such as 400, 404, 409); non-retryable. */
    data class ClientError(
        override val message: String,
        override val httpStatusCode: Int? = null,
    ) : YnabApiError() {
        override val shouldRetry: Boolean = false
    }

    /** Response body could not be parsed or lacked required fields; non-retryable. */
    data class MalformedResponse(
        override val message: String,
        override val httpStatusCode: Int? = null,
    ) : YnabApiError() {
        override val shouldRetry: Boolean = false
    }
}

/**
 * Outcome of a [YnabApiClient] call, avoiding uncaught exceptions for expected API/network errors.
 */
sealed interface YnabApiResult<out T> {
    /** Call succeeded with the parsed [value]. */
    data class Success<out T>(val value: T) : YnabApiResult<T>

    /** Call failed with a categorized [error]. */
    data class Failure(val error: YnabApiError) : YnabApiResult<Nothing>
}

// ---------------------------------------------------------------------------
// Internal wire DTOs matching YNAB OpenAPI v1.95.0 (ynab-api.json)
// ---------------------------------------------------------------------------

/** Wire wrapper for `GET /plans`. */
@Serializable
internal data class PlanSummaryResponseDto(
    val data: PlanSummaryDataDto,
)

/** Wire `data` object for `GET /plans`. */
@Serializable
internal data class PlanSummaryDataDto(
    val plans: List<PlanSummaryDto>,
)

/** Wire plan summary item from `GET /plans`. */
@Serializable
internal data class PlanSummaryDto(
    val id: String,
    val name: String,
)

/** Wire wrapper for `GET /plans/{plan_id}/accounts`. */
@Serializable
internal data class AccountsResponseDto(
    val data: AccountsDataDto,
)

/** Wire `data` object for `GET /plans/{plan_id}/accounts`. */
@Serializable
internal data class AccountsDataDto(
    val accounts: List<AccountWireDto>,
)

/** Wire account item from `GET /plans/{plan_id}/accounts`. */
@Serializable
internal data class AccountWireDto(
    val id: String,
    val name: String,
    val type: String,
    @SerialName("on_budget") val onBudget: Boolean,
    val closed: Boolean,
    val deleted: Boolean = false,
)

/** Wire request wrapper for `POST /plans/{plan_id}/transactions`. */
@Serializable
internal data class PostTransactionsWrapperDto(
    val transaction: NewTransactionWireDto,
)

/** Wire transaction body for `POST /plans/{plan_id}/transactions`. */
@Serializable
internal data class NewTransactionWireDto(
    @SerialName("account_id") val accountId: String,
    val date: String,
    val amount: Long,
    @SerialName("payee_name") val payeeName: String?,
    val memo: String?,
    val cleared: String,
    val approved: Boolean,
    @SerialName("flag_color") val flagColor: String? = null,
)

/** Wire response wrapper for `POST /plans/{plan_id}/transactions`. */
@Serializable
internal data class SaveTransactionsResponseDto(
    val data: SaveTransactionsDataDto,
)

/** Wire `data` object for `POST /plans/{plan_id}/transactions`. */
@Serializable
internal data class SaveTransactionsDataDto(
    val transaction: TransactionDetailWireDto? = null,
)

/** Wire transaction detail returned by `POST /plans/{plan_id}/transactions`. */
@Serializable
internal data class TransactionDetailWireDto(
    val id: String,
    @SerialName("account_id") val accountId: String,
    @SerialName("account_name") val accountName: String,
    val date: String,
    val amount: Long,
    @SerialName("payee_name") val payeeName: String? = null,
    val memo: String? = null,
    val cleared: String? = null,
    val approved: Boolean? = null,
    @SerialName("flag_color") val flagColor: String? = null,
    @SerialName("category_name") val categoryName: String? = null,
)

/** Wire wrapper for YNAB API error responses. */
@Serializable
internal data class ErrorResponseDto(
    val error: ErrorDetailDto? = null,
)

/** Wire error detail object returned in YNAB 4xx/5xx responses. */
@Serializable
internal data class ErrorDetailDto(
    val id: String? = null,
    val name: String? = null,
    val detail: String? = null,
)
