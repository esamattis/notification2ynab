package fi.esamatti.notification2ynab.data.model

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class AppSettings(
    val ynabApiToken: String = "",
    val ynabPlanId: String? = null,
    val ynabPlanName: String? = null,
    val duplicateWindowSeconds: Int = 120,
    val feedbackNotificationsEnabled: Boolean = true,
    val customUrlTemplate: String = "",
    val lastAccountsSyncAt: Long? = null,
) {
    val isYnabConfigured: Boolean
        get() = ynabApiToken.isNotBlank() && !ynabPlanId.isNullOrBlank()
}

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
