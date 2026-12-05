package fi.esamatti.notification2ynab.network

import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [OkHttpYnabApiClient] using OkHttp's [MockWebServer].
 */
class YnabApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpYnabApiClient

    private val testToken = "ynab_secret_pat_1234567890"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpYnabApiClient(
            baseUrl = server.url("/v1").toString(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun getPlans_success_sendsBearerHeaderAndParsesPlans() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "data": {
                        "plans": [
                          {
                            "id": "plan-1",
                            "name": "Household Budget",
                            "last_modified_on": "2026-12-01T10:00:00+00:00"
                          },
                          {
                            "id": "plan-2",
                            "name": "Travel"
                          }
                        ],
                        "default_plan": null
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.getPlans(testToken)

        assertTrue(result is YnabApiResult.Success)
        val plans = (result as YnabApiResult.Success).value
        assertEquals(
            listOf(
                YnabPlan(id = "plan-1", name = "Household Budget"),
                YnabPlan(id = "plan-2", name = "Travel"),
            ),
            plans,
        )

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/v1/plans", recorded.path)
        assertEquals("Bearer $testToken", recorded.getHeader("Authorization"))
        assertEquals("application/json", recorded.getHeader("Accept"))
    }

    @Test
    fun getAccounts_success_filtersDeletedAccounts() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "data": {
                        "accounts": [
                          {
                            "id": "acc-1",
                            "name": "Checking",
                            "type": "checking",
                            "on_budget": true,
                            "closed": false,
                            "deleted": false
                          },
                          {
                            "id": "acc-2",
                            "name": "Deleted Card",
                            "type": "creditCard",
                            "on_budget": true,
                            "closed": false,
                            "deleted": true
                          },
                          {
                            "id": "acc-3",
                            "name": "Old Savings",
                            "type": "savings",
                            "on_budget": false,
                            "closed": true,
                            "deleted": false
                          }
                        ],
                        "server_knowledge": 42
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.getAccounts(testToken, planId = "plan-abc")

        assertTrue(result is YnabApiResult.Success)
        val accounts = (result as YnabApiResult.Success).value
        assertEquals(
            listOf(
                YnabAccountDto(
                    id = "acc-1",
                    name = "Checking",
                    type = "checking",
                    onBudget = true,
                    closed = false,
                ),
                YnabAccountDto(
                    id = "acc-3",
                    name = "Old Savings",
                    type = "savings",
                    onBudget = false,
                    closed = true,
                ),
            ),
            accounts,
        )

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/v1/plans/plan-abc/accounts", recorded.path)
        assertEquals("Bearer $testToken", recorded.getHeader("Authorization"))
    }

    @Test
    fun createTransaction_success_serializesExpectedPayloadAndParsesResponse() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """
                    {
                      "data": {
                        "transaction_ids": ["tx-999"],
                        "transaction": {
                          "id": "tx-999",
                          "account_id": "acc-1",
                          "account_name": "Checking",
                          "date": "2026-12-04",
                          "amount": -6700,
                          "payee_name": "K-Market",
                          "memo": "Coffee and bun",
                          "cleared": "uncleared",
                          "approved": false,
                          "flag_color": "green",
                          "category_name": "Groceries",
                          "subtransactions": []
                        },
                        "server_knowledge": 100
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.createTransaction(
            accessToken = testToken,
            planId = "plan-1",
            request = CreateYnabTransactionRequest(
                accountId = "acc-1",
                date = "2026-12-04",
                amountMilliunits = -6700L,
                payeeName = "  K-Market  ",
                memo = "  Coffee and bun  ",
                flagColor = YnabFlagColor.GREEN,
            ),
        )

        assertTrue(result is YnabApiResult.Success)
        val created = (result as YnabApiResult.Success).value
        assertEquals(
            YnabCreatedTransaction(
                id = "tx-999",
                accountId = "acc-1",
                accountName = "Checking",
                date = "2026-12-04",
                amountMilliunits = -6700L,
                payeeName = "K-Market",
                memo = "Coffee and bun",
                flagColor = "green",
                categoryName = "Groceries",
            ),
            created,
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/plans/plan-1/transactions", recorded.path)
        assertEquals("Bearer $testToken", recorded.getHeader("Authorization"))
        assertEquals("application/json", recorded.getHeader("Accept"))
        assertTrue(
            recorded.getHeader("Content-Type").orEmpty()
                .startsWith("application/json; charset=utf-8"),
        )

        val root = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        val tx = root.getValue("transaction").jsonObject
        assertEquals("acc-1", tx.getValue("account_id").jsonPrimitive.content)
        assertEquals("2026-12-04", tx.getValue("date").jsonPrimitive.content)
        assertEquals(-6700L, tx.getValue("amount").jsonPrimitive.long)
        assertEquals("K-Market", tx.getValue("payee_name").jsonPrimitive.content)
        assertEquals("Coffee and bun", tx.getValue("memo").jsonPrimitive.content)
        assertEquals("uncleared", tx.getValue("cleared").jsonPrimitive.content)
        assertFalse(tx.getValue("approved").jsonPrimitive.boolean)
        assertEquals("green", tx.getValue("flag_color").jsonPrimitive.content)
    }

    @Test
    fun createTransaction_truncatesLongPayeeAndMemoAndHandlesNullFlag() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """
                    {
                      "data": {
                        "transaction_ids": ["tx-1000"],
                        "transaction": {
                          "id": "tx-1000",
                          "account_id": "acc-1",
                          "account_name": "Checking",
                          "date": "2026-12-04",
                          "amount": 15000,
                          "payee_name": "P",
                          "memo": "M",
                          "cleared": "uncleared",
                          "approved": false,
                          "flag_color": ""
                        },
                        "server_knowledge": 101
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val longPayee = "P".repeat(250)
        val longMemo = "M".repeat(600)

        val result = client.createTransaction(
            accessToken = testToken,
            planId = "plan-1",
            request = CreateYnabTransactionRequest(
                accountId = "acc-1",
                date = "2026-12-04",
                amountMilliunits = 15000L,
                payeeName = longPayee,
                memo = longMemo,
                flagColor = null,
            ),
        )

        assertTrue(result is YnabApiResult.Success)
        assertNull((result as YnabApiResult.Success).value.flagColor)

        val recorded = server.takeRequest()
        val tx = Json.parseToJsonElement(recorded.body.readUtf8())
            .jsonObject.getValue("transaction").jsonObject
        assertEquals(OkHttpYnabApiClient.MAX_PAYEE_NAME_LENGTH, tx.getValue("payee_name").jsonPrimitive.content.length)
        assertEquals(OkHttpYnabApiClient.MAX_MEMO_LENGTH, tx.getValue("memo").jsonPrimitive.content.length)
        assertEquals(JsonNull, tx["flag_color"])
    }

    @Test
    fun errorHandling_401_returnsUnauthorizedNonRetryable() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody(
                    """
                    {
                      "error": {
                        "id": "401",
                        "name": "unauthorized",
                        "detail": "Unauthorized"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.getPlans(testToken)

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertTrue(error is YnabApiError.Unauthorized)
        assertEquals(401, error.httpStatusCode)
        assertFalse(error.shouldRetry)
        assertEquals("Unauthorized", error.message)
    }

    @Test
    fun errorHandling_429_returnsRateLimitedRetryable() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setBody(
                    """
                    {
                      "error": {
                        "id": "429",
                        "name": "too_many_requests",
                        "detail": "Too many requests"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.getPlans(testToken)

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertTrue(error is YnabApiError.RateLimited)
        assertEquals(429, error.httpStatusCode)
        assertTrue(error.shouldRetry)
        assertEquals("Too many requests", error.message)
    }

    @Test
    fun errorHandling_503_returnsServerErrorRetryable() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setBody(
                    """
                    {
                      "error": {
                        "id": "503",
                        "name": "service_unavailable",
                        "detail": "Service temporarily unavailable"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.getAccounts(testToken, "plan-1")

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertTrue(error is YnabApiError.ServerError)
        assertEquals(503, error.httpStatusCode)
        assertTrue(error.shouldRetry)
        assertEquals("Service temporarily unavailable", error.message)
    }

    @Test
    fun errorHandling_400_returnsClientErrorWithParsedDetail() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody(
                    """
                    {
                      "error": {
                        "id": "400",
                        "name": "bad_request",
                        "detail": "transaction.date must not be in the future"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.createTransaction(
            accessToken = testToken,
            planId = "plan-1",
            request = CreateYnabTransactionRequest(
                accountId = "acc-1",
                date = "2099-01-01",
                amountMilliunits = -1000L,
                payeeName = "Future Shop",
                memo = null,
                flagColor = null,
            ),
        )

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertTrue(error is YnabApiError.ClientError)
        assertEquals(400, error.httpStatusCode)
        assertFalse(error.shouldRetry)
        assertEquals("transaction.date must not be in the future", error.message)
    }

    @Test
    fun errorHandling_malformedJson_returnsMalformedResponse() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("{ not valid json"),
        )

        val result = client.getPlans(testToken)

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertTrue(error is YnabApiError.MalformedResponse)
        assertEquals(200, error.httpStatusCode)
        assertFalse(error.shouldRetry)
    }

    @Test
    fun errorHandling_networkFailure_returnsRetryableNetworkError() = runTest {
        server.enqueue(
            MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START),
        )

        val result = client.getPlans(testToken)

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertTrue(error is YnabApiError.NetworkError)
        assertNull(error.httpStatusCode)
        assertTrue(error.shouldRetry)
    }

    @Test
    fun errorHandling_redactsAccessTokenAndBearerHeaderFromErrorDetails() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody(
                    """
                    {
                      "error": {
                        "id": "401",
                        "name": "unauthorized",
                        "detail": "Rejected token $testToken in header Bearer another_secret_value"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val result = client.getPlans(testToken)

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertFalse("Raw token must be redacted", error.message.contains(testToken))
        assertFalse("Bearer token must be redacted", error.message.contains("another_secret_value"))
        assertTrue(error.message.contains("[REDACTED]"))
        assertTrue(error.message.contains("Bearer [REDACTED]"))
    }

    @Test
    fun deleteTransaction_success_sendsDeleteToTransactionPath() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"data":{"transaction":{"id":"tx-1","deleted":true},"server_knowledge":5}}"""),
        )

        val result = client.deleteTransaction(testToken, "plan-1", "tx-1")

        assertTrue(result is YnabApiResult.Success)
        val recorded = server.takeRequest()
        assertEquals("DELETE", recorded.method)
        assertEquals("/v1/plans/plan-1/transactions/tx-1", recorded.path)
        assertEquals("Bearer $testToken", recorded.getHeader("Authorization"))
    }

    @Test
    fun deleteTransaction_notFound_reportsClientError404() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(404)
                .setBody("""{"error":{"id":"404.2","name":"resource_not_found","detail":"Resource not found"}}"""),
        )

        val result = client.deleteTransaction(testToken, "plan-1", "tx-missing")

        assertTrue(result is YnabApiResult.Failure)
        val error = (result as YnabApiResult.Failure).error
        assertTrue(error is YnabApiError.ClientError)
        assertEquals(404, error.httpStatusCode)
    }
}
