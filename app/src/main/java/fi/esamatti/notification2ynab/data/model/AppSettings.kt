package fi.esamatti.notification2ynab.data.model

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Persisted application preferences and YNAB connection settings.
 * The [ynabApiToken] is encrypted at rest by [fi.esamatti.notification2ynab.data.settings.EncryptedSettingsStore]
 * and must never be logged or exposed in error messages.
 */
data class AppSettings(
    val ynabApiToken: String = "",
    val ynabPlanId: String? = null,
    val ynabPlanName: String? = null,
    val duplicateWindowSeconds: Int = DEFAULT_DUPLICATE_WINDOW_SECONDS,
    val feedbackNotificationsEnabled: Boolean = true,
    val customUrlTemplate: String = "",
    val lastAccountsSyncAt: Long? = null,
) {
    /** `true` when both a Personal Access Token and a target YNAB plan are configured. */
    val isYnabConfigured: Boolean
        get() = ynabApiToken.isNotBlank() && !ynabPlanId.isNullOrBlank()

    companion object {
        /** Default duplicate suppression window in seconds (5 minutes). */
        const val DEFAULT_DUPLICATE_WINDOW_SECONDS: Int = 300
    }
}

/**
 * Renders a user-configured HTTP(S) transaction URL [template] by substituting URL-encoded
 * `{transaction_id}`, `{account_id}`, and `{plan_id}` placeholders.
 *
 * Returns `null` if [template] or [transactionId] is blank or the rendered URI is not a valid
 * `http`/`https` URL with a non-blank host.
 */
fun renderCustomTransactionUrl(
    template: String,
    transactionId: String,
    accountId: String? = null,
    planId: String? = null,
): String? {
    val trimmedTemplate = template.trim()
    val trimmedTxId = transactionId.trim()
    if (trimmedTemplate.isEmpty() || trimmedTxId.isEmpty()) {
        return null
    }

    val rendered = trimmedTemplate
        .replace("{transaction_id}", encodeUrlSegment(trimmedTxId))
        .replace("{account_id}", encodeUrlSegment(accountId?.trim().orEmpty()))
        .replace("{plan_id}", encodeUrlSegment(planId?.trim().orEmpty()))

    return try {
        val uri = URI(rendered)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return null
        }
        if (uri.host.isNullOrBlank()) {
            return null
        }
        uri.toASCIIString()
    } catch (_: Exception) {
        null
    }
}

private fun encodeUrlSegment(value: String): String {
    if (value.isEmpty()) return ""
    return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
