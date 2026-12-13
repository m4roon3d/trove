package com.keepsakeai.app.data.preferences

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class ApiKeyStore(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "keepsake_ai_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var geminiKey: String
        get() = prefs.getString("gemini_key", "") ?: ""
        set(value) = prefs.edit().putString("gemini_key", value.trim()).apply()

    var openAiKey: String
        get() = prefs.getString("openai_key", "") ?: ""
        set(value) = prefs.edit().putString("openai_key", value.trim()).apply()

    /** WeatherAPI.com, for live current conditions. */
    var weatherKey: String
        get() = prefs.getString("weatherapi_key", "") ?: ""
        set(value) = prefs.edit().putString("weatherapi_key", value.trim()).apply()

    var perplexityKey: String
        get() = prefs.getString("perplexity_key", "") ?: ""
        set(value) = prefs.edit().putString("perplexity_key", value.trim()).apply()

    var defaultCurrency: String
        get() = prefs.getString("default_currency", "INR") ?: "INR"
        set(value) = prefs.edit().putString("default_currency", value.trim().uppercase()).apply()

    var biometricLockEnabled: Boolean
        get() = prefs.getBoolean("biometric_lock_enabled", false)
        set(value) = prefs.edit().putBoolean("biometric_lock_enabled", value).apply()

    fun emailPassword(accountId: String): String = prefs.getString("email_pw_$accountId", "") ?: ""

    fun setEmailPassword(accountId: String, password: String?) {
        if (password == null) prefs.edit().remove("email_pw_$accountId").apply()
        else prefs.edit().putString("email_pw_$accountId", password.trim()).apply()
    }
}
