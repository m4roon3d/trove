package com.keepsakeai.app.link

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.keepsakeai.app.data.preferences.ApiKeyStore
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.app.expiry.Expiries
import com.keepsakeai.core.TroveLinkContract as C

/**
 * trove's side of the link with Meter Mate and Radar (see [C]). Guarded by a signature permission, so only apps
 * signed with trove's own key get in. Cards they post land in the normal reminder list: expiries get trove's usual
 * month and week heads-ups and renewal guides; Meter Mate's warnings show on Home like any other due card.
 */
class TroveLinkProvider : ContentProvider() {
    private val ctx get() = context!!.applicationContext

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? =
        when (uri.pathSegments.firstOrNull()) {
            C.PATH_KEYS -> {
                val keys = runCatching { ApiKeyStore(ctx) }.getOrNull()
                MatrixCursor(arrayOf(C.COL_GEMINI, C.COL_WEATHER)).apply {
                    addRow(arrayOf(keys?.geminiKey.orEmpty(), keys?.weatherKey.orEmpty()))
                }
            }
            C.PATH_THEME -> {
                val t = com.keepsakeai.app.ui.theme.ThemeStore.saved(ctx)
                MatrixCursor(arrayOf("palette", "mode", "festive", "lat", "lng")).apply {
                    addRow(arrayOf(t["palette"], t["mode"], if (t["festive"] == true) "1" else "0", t["lat"], t["lng"]))
                }
            }
            C.PATH_EXPIRIES -> {
                val now = System.currentTimeMillis()
                MatrixCursor(arrayOf(C.COL_ID, C.COL_TITLE, C.COL_AT, C.COL_STATUS)).apply {
                    Expiries.list(ReminderStore(ctx).all(), now).forEach { addRow(arrayOf(it.id, it.title, it.atMillis, it.status)) }
                }
            }
            else -> null
        }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        if (uri.pathSegments.firstOrNull() != C.PATH_REMINDERS || values == null) return null
        val title = values.getAsString(C.COL_TITLE)?.trim()?.take(120).orEmpty()
        val at = values.getAsLong(C.COL_AT) ?: return null
        if (title.isBlank()) return null
        val kind = values.getAsString(C.COL_KIND)?.takeIf { it in setOf("expiry", "due", "deadline", "event") } ?: "due"
        val store = ReminderStore(ctx)
        val existing = store.all()
        val asked = values.getAsLong(C.COL_TROVE_ID)
        val id = asked?.takeIf { a -> existing.any { it.id == a } }
            ?: C.stableId(values.getAsString(C.COL_SOURCE).orEmpty(), values.getAsString(C.COL_KEY).orEmpty())
        val old = existing.firstOrNull { it.id == id }
        val changedDate = old != null && old.atMillis != at
        val r = KeepReminder(
            id = id, title = title, atMillis = at, kind = kind, memoryId = old?.memoryId ?: 0L,
            // A new date (renewed, a new bill cycle) brings a dismissed card back; otherwise keep what you chose.
            status = if (old == null || changedDate) "suggested" else old.status,
            notifyAt = 0L,
            hasTime = (values.getAsInteger(C.COL_HAS_TIME) ?: 0) == 1,
        )
        // A twin trove already had (same day, same subject) stands for it; hand back that one's id.
        val saved = store.add(r, force = true)
        return Uri.withAppendedPath(uri, saved.id.toString())
    }

    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int {
        val segs = uri.pathSegments
        if (segs.size != 2 || segs[0] != C.PATH_REMINDERS) return 0
        val id = segs[1].toLongOrNull() ?: return 0
        val store = ReminderStore(ctx)
        // Only take away what a companion made; an expiry trove found itself is dismissed rather than deleted.
        if (store.all().none { it.id == id }) return 0
        if (C.isCompanionId(id)) store.remove(id) else store.update(id) { it.copy(status = "dismissed") }
        return 1
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun getType(uri: Uri): String? = null
}
