package fi.esamatti.notification2ynab.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import fi.esamatti.notification2ynab.data.model.AppSettings
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Symmetric cipher contract used by [EncryptedSettingsStore] to encrypt and decrypt the YNAB
 * Personal Access Token at rest.
 */
interface TokenCipher {
    /** Encrypts [plaintext] into an encoded ciphertext string. */
    fun encrypt(plaintext: String): String

    /** Decrypts [ciphertext], returning `null` if the payload is corrupted or cannot be decrypted. */
    fun decrypt(ciphertext: String): String?
}

/**
 * Android Keystore-backed AES-256-GCM implementation of [TokenCipher].
 */
class AndroidKeystoreTokenCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : TokenCipher {

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(ciphertext: String): String? {
        return try {
            val combined = Base64.decode(ciphertext, Base64.NO_WRAP)
            if (combined.size < 2) return null
            val ivLength = combined[0].toInt() and 0xFF
            if (ivLength <= 0 || combined.size <= 1 + ivLength) return null
            val iv = combined.copyOfRange(1, 1 + ivLength)
            val encrypted = combined.copyOfRange(1 + ivLength, combined.size)
            val key = getExistingSecretKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun getExistingSecretKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "notification2ynab_token_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}

/**
 * [SettingsStore] backed by private [SharedPreferences] that encrypts the YNAB Personal Access
 * Token at rest via [TokenCipher] while keeping non-sensitive preferences readable synchronously.
 */
class EncryptedSettingsStore(
    private val prefs: SharedPreferences,
    private val tokenCipher: TokenCipher = AndroidKeystoreTokenCipher(),
) : SettingsStore {

    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        tokenCipher = AndroidKeystoreTokenCipher(),
    )

    private val lock = Any()
    private val _settings = MutableStateFlow(load())
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    override fun update(transform: (AppSettings) -> AppSettings) {
        synchronized(lock) {
            val previous = _settings.value
            val updated = transform(previous).let {
                it.copy(duplicateWindowSeconds = it.duplicateWindowSeconds.coerceAtLeast(0))
            }
            save(updated, tokenChanged = updated.ynabApiToken != previous.ynabApiToken)
            _settings.value = updated
        }
    }

    private fun load(): AppSettings {
        val encryptedToken = prefs.getString(KEY_YNAB_API_TOKEN_ENC, null)
        val token = if (!encryptedToken.isNullOrEmpty()) {
            tokenCipher.decrypt(encryptedToken).orEmpty()
        } else {
            ""
        }
        val lastSyncRaw = prefs.getLong(KEY_LAST_ACCOUNTS_SYNC_AT, -1L)
        return AppSettings(
            ynabApiToken = token,
            ynabPlanId = prefs.getString(KEY_YNAB_PLAN_ID, null),
            ynabPlanName = prefs.getString(KEY_YNAB_PLAN_NAME, null),
            duplicateWindowSeconds = prefs
                .getInt(KEY_DUPLICATE_WINDOW_SECONDS, AppSettings.DEFAULT_DUPLICATE_WINDOW_SECONDS)
                .coerceAtLeast(0),
            feedbackNotificationsEnabled = prefs.getBoolean(KEY_FEEDBACK_NOTIFICATIONS_ENABLED, true),
            customUrlTemplate = prefs.getString(KEY_CUSTOM_URL_TEMPLATE, "") ?: "",
            lastAccountsSyncAt = if (lastSyncRaw > 0L) lastSyncRaw else null,
        )
    }

    private fun save(settings: AppSettings, tokenChanged: Boolean) {
        prefs.edit().apply {
            if (tokenChanged) {
                if (settings.ynabApiToken.isBlank()) {
                    remove(KEY_YNAB_API_TOKEN_ENC)
                } else {
                    putString(KEY_YNAB_API_TOKEN_ENC, tokenCipher.encrypt(settings.ynabApiToken))
                }
            }
            if (settings.ynabPlanId.isNullOrBlank()) {
                remove(KEY_YNAB_PLAN_ID)
            } else {
                putString(KEY_YNAB_PLAN_ID, settings.ynabPlanId)
            }
            if (settings.ynabPlanName.isNullOrBlank()) {
                remove(KEY_YNAB_PLAN_NAME)
            } else {
                putString(KEY_YNAB_PLAN_NAME, settings.ynabPlanName)
            }
            putInt(KEY_DUPLICATE_WINDOW_SECONDS, settings.duplicateWindowSeconds)
            putBoolean(KEY_FEEDBACK_NOTIFICATIONS_ENABLED, settings.feedbackNotificationsEnabled)
            putString(KEY_CUSTOM_URL_TEMPLATE, settings.customUrlTemplate)
            if (settings.lastAccountsSyncAt != null) {
                putLong(KEY_LAST_ACCOUNTS_SYNC_AT, settings.lastAccountsSyncAt)
            } else {
                remove(KEY_LAST_ACCOUNTS_SYNC_AT)
            }
            apply()
        }
    }

    companion object {
        const val PREFS_NAME = "notification2ynab_settings"
        private const val KEY_YNAB_API_TOKEN_ENC = "ynab_api_token_enc"
        private const val KEY_YNAB_PLAN_ID = "ynab_plan_id"
        private const val KEY_YNAB_PLAN_NAME = "ynab_plan_name"
        private const val KEY_DUPLICATE_WINDOW_SECONDS = "duplicate_window_seconds"
        private const val KEY_FEEDBACK_NOTIFICATIONS_ENABLED = "feedback_notifications_enabled"
        private const val KEY_CUSTOM_URL_TEMPLATE = "custom_url_template"
        private const val KEY_LAST_ACCOUNTS_SYNC_AT = "last_accounts_sync_at"
    }
}
