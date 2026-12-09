package com.smartagent.clipboard.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.smartagent.clipboard.BuildConfig

/**
 * Holds the AI API key. Priority:
 * 1. Key pasted in-app, stored in EncryptedSharedPreferences (Android Keystore backed).
 * 2. Debug builds only: key from local.properties injected into BuildConfig
 *    (never committed to version control).
 *
 * If the Keystore is unavailable on a device (rare vendor bugs) we fall back to
 * a regular private preferences file and log a warning.
 */
class ApiKeyProvider(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "agent_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        Log.w(TAG, "Keystore unavailable, falling back to private prefs", e)
        context.getSharedPreferences("agent_prefs_fallback", Context.MODE_PRIVATE)
    }

    fun getApiKey(): String? {
        prefs.getString(KEY, null)?.takeIf { it.isNotBlank() }?.let { return it }
        return BuildConfig.AI_API_KEY_DEBUG.takeIf { it.isNotBlank() }
    }

    fun hasApiKey(): Boolean = getApiKey() != null

    fun setApiKey(key: String) {
        prefs.edit().putString(KEY, key.trim()).apply()
    }

    fun clearApiKey() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val TAG = "ApiKeyProvider"
        const val KEY = "ai_api_key"
    }
}
