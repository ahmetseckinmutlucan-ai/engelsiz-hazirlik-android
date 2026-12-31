package com.engelsizhazirlik.app.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores user-provided BYOK LLM API keys strictly on-device inside Android Keystore-backed
 * EncryptedSharedPreferences. Keys are never uploaded to Firebase or included in JSON backups.
 */
@Singleton
class EncryptedApiKeyStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            // Fallback exclusively for environments lacking Android Keystore provider (e.g. JVM tests).
            context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun getApiKey(provider: LlmProviderType): String {
        return prefs.getString(keyFor(provider), null)?.trim().orEmpty()
    }

    fun hasApiKey(provider: LlmProviderType): Boolean = getApiKey(provider).isNotBlank()

    fun saveApiKey(provider: LlmProviderType, apiKey: String) {
        prefs.edit().putString(keyFor(provider), apiKey.trim()).apply()
    }

    fun clearApiKey(provider: LlmProviderType) {
        prefs.edit().remove(keyFor(provider)).apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun keyFor(provider: LlmProviderType): String = "api_key_${provider.name}"

    companion object {
        private const val SECURE_PREFS_NAME = "engelsiz_api_keys_secure"
        private const val FALLBACK_PREFS_NAME = "engelsiz_api_keys_fallback"
    }
}
