package com.keepsakeai.core

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * The Gemini key for a companion app: trove's when trove is linked, so it's set once; otherwise one pasted into
 * this app, kept encrypted on the phone.
 */
class Keys(context: Context, private val link: TroveLink) {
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
        val fromTrove = link.keys().first
        if (fromTrove.isNotBlank()) return fromTrove to "trove"
        return ownGemini.takeIf { it.isNotBlank() }?.let { it to "this app" }
    }
}
