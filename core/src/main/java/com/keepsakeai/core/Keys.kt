package com.keepsakeai.core

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * The Gemini key for a companion app: its own, if you've added one (kept encrypted on the phone); otherwise,
 * for convenience, the one saved in trove.
 */
class Keys(context: Context, private val link: TroveLink? = null) {
    private val prefs = runCatching {
        EncryptedSharedPreferences.create(
            context.applicationContext, "companion_keys",
            MasterKey.Builder(context.applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrNull()

    var ownGemini: String
        get() = prefs?.getString("gemini", "").orEmpty()
        set(v) { prefs?.edit()?.putString("gemini", v.trim())?.apply() }

    /** Where the key in use comes from: "trove", "this app" or null when there's none. */
    fun gemini(): Pair<String, String>? {
        ownGemini.takeIf { it.isNotBlank() }?.let { return it to "this app" }
        return link?.keys()?.first?.takeIf { it.isNotBlank() }?.let { it to "trove" }
    }
}
