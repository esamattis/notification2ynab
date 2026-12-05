package fi.esamatti.notification2ynab.network

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Client for the YNAB REST API v1 (`https://api.ynab.com/v1`).
 *
 * All methods execute off the main thread and return [YnabApiResult] instead of throwing
 * network or serialization exceptions. Error messages never contain raw bearer tokens.
 */
interface YnabApiClient {
    /**
     * Fetches the list of YNAB plans (budgets) accessible with [accessToken] via `GET /plans`.
     */
    suspend fun getPlans(accessToken: String): YnabApiResult<List<YnabPlan>>

    /**
     * Fetches non-deleted accounts for [planId] via `GET /plans/{plan_id}/accounts`.
     */
    suspend fun getAccounts(
        accessToken: String,
        planId: String,
    ): YnabApiResult<List<YnabAccountDto>>

    /**
     * Creates a single transaction in [planId] via `POST /plans/{plan_id}/transactions`.
     */
    suspend fun createTransaction(
        accessToken: String,
        planId: String,
        request: CreateYnabTransactionRequest,
    ): YnabApiResult<YnabCreatedTransaction>

    /**
     * Deletes the transaction [transactionId] in [planId] via
     * `DELETE /plans/{plan_id}/transactions/{transaction_id}`.
     *
     * A `404` is reported as [YnabApiError.ClientError] with `httpStatusCode = 404` so callers can
     * treat an already-deleted transaction as success.
     */
    suspend fun deleteTransaction(
        accessToken: String,
        planId: String,
        transactionId: String,
    ): YnabApiResult<Unit>
}

/**
 * OkHttp + `kotlinx.serialization` implementation of [YnabApiClient].
 *
 * @param baseUrl Base API URL (defaults to [DEFAULT_BASE_URL]); overridable for `MockWebServer` tests.
 * @param httpClient Configured [OkHttpClient] instance (defaults to [defaultHttpClient]).
 * @param ioDispatcher Coroutine dispatcher used for blocking OkHttp calls (defaults to [Dispatchers.IO]).
 */
class OkHttpYnabApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : YnabApiClient {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun getPlans(accessToken: String): YnabApiResult<List<YnabPlan>> {
        val url = buildUrl("plans")
        return executeGet(url, accessToken) { body ->
            val dto = json.decodeFromString<PlanSummaryResponseDto>(body)
            dto.data.plans.map { plan ->
                YnabPlan(id = plan.id, name = plan.name)
            }
        }
    }

    override suspend fun getAccounts(
        accessToken: String,
        planId: String,
    ): YnabApiResult<List<YnabAccountDto>> {
        val url = buildUrl("plans", planId, "accounts")
        return executeGet(url, accessToken) { body ->
            val dto = json.decodeFromString<AccountsResponseDto>(body)
            dto.data.accounts
                .filterNot { it.deleted }
                .map { account ->
                    YnabAccountDto(
                        id = account.id,
                        name = account.name,
                        type = account.type,
                        onBudget = account.onBudget,
                        closed = account.closed,
                    )
                }
        }
    }

    override suspend fun createTransaction(
        accessToken: String,
        planId: String,
        request: CreateYnabTransactionRequest,
    ): YnabApiResult<YnabCreatedTransaction> {
        if (accessToken.isBlank()) {
            return YnabApiResult.Failure(
                YnabApiError.Unauthorized(message = "YNAB access token is missing."),
            )
        }

        val url = buildUrl("plans", planId, "transactions")
        val payload = PostTransactionsWrapperDto(
            transaction = NewTransactionWireDto(
                accountId = request.accountId,
                date = request.date,
                amount = request.amountMilliunits,
                payeeName = request.payeeName.trim().take(MAX_PAYEE_NAME_LENGTH).ifEmpty { null },
                memo = request.memo?.trim()?.take(MAX_MEMO_LENGTH)?.ifEmpty { null },
                cleared = request.cleared,
                approved = request.approved,
                flagColor = request.flagColor?.apiValue,
            ),
        )
        val serializedBody = json.encodeToString(payload)
        val httpRequest = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${accessToken.trim()}")
            .header("Accept", ACCEPT_JSON)
            .post(serializedBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return executeRequest(httpRequest, accessToken) { body ->
            val dto = json.decodeFromString<SaveTransactionsResponseDto>(body)
            val tx = dto.data.transaction
                ?: throw SerializationException("Missing 'data.transaction' in YNAB response.")
            YnabCreatedTransaction(
                id = tx.id,
                accountId = tx.accountId,
                accountName = tx.accountName,
                date = tx.date,
                amountMilliunits = tx.amount,
                payeeName = tx.payeeName,
                memo = tx.memo,
                flagColor = tx.flagColor?.ifBlank { null },
                categoryName = tx.categoryName?.ifBlank { null },
            )
        }
    }

    override suspend fun deleteTransaction(
        accessToken: String,
        planId: String,
        transactionId: String,
    ): YnabApiResult<Unit> {
        if (accessToken.isBlank()) {
            return YnabApiResult.Failure(
                YnabApiError.Unauthorized(message = "YNAB access token is missing."),
            )
        }

        val url = buildUrl("plans", planId, "transactions", transactionId)
        val httpRequest = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${accessToken.trim()}")
            .header("Accept", ACCEPT_JSON)
            .delete()
            .build()

        // The response echoes the deleted transaction; only success matters here.
        return executeRequest(httpRequest, accessToken) { }
    }

    private suspend fun <T> executeGet(
        url: HttpUrl,
        accessToken: String,
        parse: (String) -> T,
    ): YnabApiResult<T> {
        if (accessToken.isBlank()) {
            return YnabApiResult.Failure(
                YnabApiError.Unauthorized(message = "YNAB access token is missing."),
            )
        }

        val httpRequest = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${accessToken.trim()}")
            .header("Accept", ACCEPT_JSON)
            .get()
            .build()

        return executeRequest(httpRequest, accessToken, parse)
    }

    private suspend fun <T> executeRequest(
        request: Request,
        accessToken: String,
        parse: (String) -> T,
    ): YnabApiResult<T> = withContext(ioDispatcher) {
        try {
            httpClient.newCall(request).execute().use { response ->
                val statusCode = response.code
                val responseBody = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    return@withContext YnabApiResult.Failure(
                        mapHttpError(
                            statusCode = statusCode,
                            statusMessage = response.message,
                            responseBody = responseBody,
                            accessToken = accessToken,
                        ),
                    )
                }

                if (responseBody.isBlank()) {
                    return@withContext YnabApiResult.Failure(
                        YnabApiError.MalformedResponse(
                            message = "Empty response body from YNAB API (HTTP $statusCode).",
                            httpStatusCode = statusCode,
                        ),
                    )
                }

                try {
                    YnabApiResult.Success(parse(responseBody))
                } catch (e: SerializationException) {
                    YnabApiResult.Failure(
                        YnabApiError.MalformedResponse(
                            message = redactSensitiveData(
                                message = "Failed to parse YNAB API response: ${e.message ?: "invalid JSON"}",
                                accessToken = accessToken,
                            ),
                            httpStatusCode = statusCode,
                        ),
                    )
                } catch (e: IllegalArgumentException) {
                    YnabApiResult.Failure(
                        YnabApiError.MalformedResponse(
                            message = redactSensitiveData(
                                message = "Failed to parse YNAB API response: ${e.message ?: "invalid data"}",
                                accessToken = accessToken,
                            ),
                            httpStatusCode = statusCode,
                        ),
                    )
                }
            }
        } catch (e: IOException) {
            YnabApiResult.Failure(
                YnabApiError.NetworkError(
                    message = redactSensitiveData(
                        message = e.message ?: "Network error while contacting YNAB API.",
                        accessToken = accessToken,
                    ),
                ),
            )
        }
    }

    private fun mapHttpError(
        statusCode: Int,
        statusMessage: String,
        responseBody: String,
        accessToken: String,
    ): YnabApiError {
        val parsedDetail = parseYnabErrorDetail(responseBody)
        val rawMessage = parsedDetail
            ?: statusMessage.takeIf { it.isNotBlank() }?.let { "HTTP $statusCode: $it" }
            ?: "HTTP $statusCode"
        val safeMessage = redactSensitiveData(rawMessage, accessToken)

        return when (statusCode) {
            401, 403 -> YnabApiError.Unauthorized(message = safeMessage, httpStatusCode = statusCode)
            429 -> YnabApiError.RateLimited(message = safeMessage, httpStatusCode = statusCode)
            in 500..599 -> YnabApiError.ServerError(message = safeMessage, httpStatusCode = statusCode)
            in 400..499 -> YnabApiError.ClientError(message = safeMessage, httpStatusCode = statusCode)
            else -> YnabApiError.MalformedResponse(message = safeMessage, httpStatusCode = statusCode)
        }
    }

    private fun parseYnabErrorDetail(responseBody: String): String? {
        if (responseBody.isBlank()) return null
        return try {
            val errorDto = json.decodeFromString<ErrorResponseDto>(responseBody).error
                ?: return null
            val detail = errorDto.detail?.trim().orEmpty()
            val name = errorDto.name?.trim().orEmpty()
            when {
                detail.isNotEmpty() -> detail
                name.isNotEmpty() -> name
                else -> null
            }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun buildUrl(vararg pathSegments: String): HttpUrl {
        val builder = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
        for (segment in pathSegments) {
            builder.addPathSegment(segment)
        }
        return builder.build()
    }

    companion object {
        /** Default YNAB REST API v1 base URL. */
        const val DEFAULT_BASE_URL: String = "https://api.ynab.com/v1"

        /** Maximum `payee_name` length permitted by the YNAB API (`ynab-api.json`). */
        const val MAX_PAYEE_NAME_LENGTH: Int = 200

        /** Maximum `memo` length permitted by the YNAB API (`ynab-api.json`). */
        const val MAX_MEMO_LENGTH: Int = 500

        private const val ACCEPT_JSON = "application/json"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val BEARER_TOKEN_REGEX = Regex("(?i)Bearer\\s+\\S+")

        /**
         * Builds the default [OkHttpClient] with conservative timeouts suitable for mobile networks.
         */
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        /**
         * Strips [accessToken] and any `Bearer <token>` substrings from [message] so credentials
         * are never persisted to Room, shown in UI error banners, or written to logs.
         */
        internal fun redactSensitiveData(message: String, accessToken: String): String {
            var sanitized = BEARER_TOKEN_REGEX.replace(message, "Bearer [REDACTED]")
            val trimmed = accessToken.trim()
            if (trimmed.isNotEmpty()) {
                sanitized = sanitized.replace(trimmed, "[REDACTED]")
            }
            if (accessToken.isNotEmpty() && accessToken != trimmed) {
                sanitized = sanitized.replace(accessToken, "[REDACTED]")
            }
            return sanitized
        }
    }
}
