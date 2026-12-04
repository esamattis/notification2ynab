package fi.esamatti.notification2ynab.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPayloadTest {
    @Test
    fun encodeAndDecodeRoundTrip() {
        val payload = NotificationPayload(
            packageName = "com.example.bank",
            appName = "Example Bank",
            title = "Card payment",
            text = "You paid 12.50 EUR at Coffee Shop",
            bigText = "You paid 12.50 EUR at Coffee Shop using card *1234",
            channelId = "payments",
            isOngoing = false,
            isGroupSummary = false,
            postTime = 1733330000000L,
            receivedAt = 1733330001000L,
            notificationId = 42,
            tag = "tx-42",
        )

        val encoded = PayloadJson.encode(payload)
        val decoded = PayloadJson.decode(encoded)

        assertEquals(payload, decoded)
        assertTrue(encoded.contains("\"packageName\":\"com.example.bank\""))
        assertTrue(encoded.contains("\"subText\":null"))
    }

    @Test
    fun formatPrettyIndentsValidJsonAndFallsBackOnInvalid() {
        val raw = """{"packageName":"com.example.bank","amount":1250}"""
        val pretty = PayloadJson.formatPretty(raw)
        assertTrue(pretty.contains("\n"))
        assertTrue(pretty.contains("\"packageName\""))

        val invalid = "{not valid json"
        assertEquals(invalid, PayloadJson.formatPretty(invalid))
    }
}
