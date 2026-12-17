package com.keepsakeai.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri

/**
 * The contract between trove and its companion apps. trove serves it from a signature-protected provider at
 * `<trove applicationId>.link`, so only apps signed with the same key can use it.
 *
 *  - `keys`      (query)  the Gemini and WeatherAPI keys saved in trove, so you only set them once.
 *  - `expiries`  (query)  everything trove knows that ends: warranties, insurance, passports, PUC…
 *  - `reminders` (insert) post or update a card in trove. trove shows it on Home and, for kind "expiry",
 *                         sends its usual heads-ups a month and a week before, and writes a renewal guide.
 *  - `reminders/<id>` (delete) take a card away again.
 */
object TroveLinkContract {
    const val PERMISSION = "com.keepsakeai.permission.TROVE_LINK"
    const val PATH_KEYS = "keys"
    const val PATH_EXPIRIES = "expiries"
    const val PATH_REMINDERS = "reminders"
    /** trove's chosen look: palette id, mode, festive touches, rough location (for sunset). */
    const val PATH_THEME = "theme"

    // keys
    const val COL_GEMINI = "gemini"
    const val COL_WEATHER = "weather"

    // expiries / reminders
    const val COL_ID = "id"
    const val COL_TITLE = "title"
    const val COL_AT = "at"
    const val COL_KIND = "kind"
    const val COL_STATUS = "status"
    const val COL_HAS_TIME = "has_time"
    /** Insert only: who posted it and its stable key there, e.g. "radar" + "item-17". Same pair = same card. */
    const val COL_SOURCE = "source"
    const val COL_KEY = "key"
    /** Insert only: update this existing trove card instead of making a new one (an expiry Radar imported). */
    const val COL_TROVE_ID = "trove_id"

    /** A stable trove card id for a companion's item, well away from trove's own time-based ids. */
    fun stableId(source: String, key: String): Long =
        9_000_000_000_000_000L + (("$source/$key").hashCode().toLong() and 0x7FFFFFFFL)

    fun isCompanionId(id: Long) = id >= 9_000_000_000_000_000L
}

/** One thing trove knows that ends. */
data class TroveExpiry(val id: Long, val title: String, val atMillis: Long, val status: String)

/** Client side of the link, used by Meter Mate and Radar. Every call is safe when trove isn't installed. */
class TroveLink(context: Context, private val authority: String) {
    private val app = context.applicationContext
    private fun uri(path: String) = Uri.parse("content://$authority/$path")

    /** True when trove is installed and lets this app in. */
    fun available(): Boolean = runCatching {
        app.packageManager.resolveContentProvider(authority, 0) != null &&
            app.checkSelfPermission(TroveLinkContract.PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** (gemini, weather) keys from trove; blanks when not set or trove is missing. */
    fun keys(): Pair<String, String> = runCatching {
        app.contentResolver.query(uri(TroveLinkContract.PATH_KEYS), null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(c.getColumnIndexOrThrow(TroveLinkContract.COL_GEMINI)).orEmpty() to
                    c.getString(c.getColumnIndexOrThrow(TroveLinkContract.COL_WEATHER)).orEmpty()
            } else null
        }
    }.getOrNull() ?: ("" to "")

    /** Takes trove's palette and light/dark choice, so the companions look like trove. Lagoon when trove is missing. */
    fun adoptTheme() {
        runCatching {
            app.contentResolver.query(uri(TroveLinkContract.PATH_THEME), null, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use
                fun str(k: String) = c.getColumnIndex(k).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getString(it) }
                fun dbl(k: String) = c.getColumnIndex(k).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getDouble(it) }
                com.keepsakeai.app.ui.theme.ThemeStore.adopt(
                    str("palette"), str("mode"), str("festive") != "0", dbl("lat"), dbl("lng"),
                )
            }
        }
    }

    fun expiries(): List<TroveExpiry> = runCatching {
        app.contentResolver.query(uri(TroveLinkContract.PATH_EXPIRIES), null, null, null, null)?.use { c ->
            val out = mutableListOf<TroveExpiry>()
            while (c.moveToNext()) {
                out += TroveExpiry(
                    c.getLong(c.getColumnIndexOrThrow(TroveLinkContract.COL_ID)),
                    c.getString(c.getColumnIndexOrThrow(TroveLinkContract.COL_TITLE)).orEmpty(),
                    c.getLong(c.getColumnIndexOrThrow(TroveLinkContract.COL_AT)),
                    c.getString(c.getColumnIndexOrThrow(TroveLinkContract.COL_STATUS)).orEmpty(),
                )
            }
            out
        }
    }.getOrNull() ?: emptyList()

    /**
     * Posts or updates a card in trove and returns its trove id, or null if trove isn't there.
     * [kind] is "expiry" for things that end, "due" for something to act on by [atMillis].
     */
    fun post(
        source: String, key: String, title: String, atMillis: Long, kind: String,
        hasTime: Boolean = false, troveId: Long? = null,
    ): Long? = runCatching {
        val v = ContentValues().apply {
            put(TroveLinkContract.COL_SOURCE, source)
            put(TroveLinkContract.COL_KEY, key)
            put(TroveLinkContract.COL_TITLE, title)
            put(TroveLinkContract.COL_AT, atMillis)
            put(TroveLinkContract.COL_KIND, kind)
            put(TroveLinkContract.COL_HAS_TIME, if (hasTime) 1 else 0)
            troveId?.let { put(TroveLinkContract.COL_TROVE_ID, it) }
        }
        app.contentResolver.insert(uri(TroveLinkContract.PATH_REMINDERS), v)?.lastPathSegment?.toLongOrNull()
    }.getOrNull()

    fun remove(troveId: Long): Boolean = runCatching {
        app.contentResolver.delete(uri("${TroveLinkContract.PATH_REMINDERS}/$troveId"), null, null) > 0
    }.getOrDefault(false)

    /** Opens trove, if it's installed. */
    fun open(): Boolean = runCatching {
        val pkg = authority.removeSuffix(".link")
        val i = app.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        app.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
