package fi.esamatti.notification2ynab.data.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * Serializable snapshot of an Android notification's metadata and text extras, stored in
 * `recorded_notifications.payloadJson` for inspection, reprocessing, and rule authoring.
 */
@Serializable
data class NotificationPayload(
    val packageName: String,
    val appName: String,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val subText: String? = null,
    val infoText: String? = null,
    val summaryText: String? = null,
    val tickerText: String? = null,
    val channelId: String? = null,
    val category: String? = null,
    val groupKey: String? = null,
    val isOngoing: Boolean = false,
    val isGroupSummary: Boolean = false,
    val postTime: Long,
    val receivedAt: Long,
    val notificationId: Int = 0,
    val tag: String? = null,
)

/** JSON serialization helpers for [NotificationPayload]. */
@OptIn(ExperimentalSerializationApi::class)
object PayloadJson {
    val compact: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = true
    }

    val pretty: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = true
        prettyPrint = true
    }

    fun encode(payload: NotificationPayload): String =
        compact.encodeToString(NotificationPayload.serializer(), payload)

    fun decode(rawJson: String): NotificationPayload =
        compact.decodeFromString(NotificationPayload.serializer(), rawJson)

    fun formatPretty(rawJson: String): String =
        try {
            val element = compact.parseToJsonElement(rawJson)
            pretty.encodeToString(JsonElement.serializer(), element)
        } catch (_: Exception) {
            rawJson
        }
}
