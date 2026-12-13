package com.keepsakeai.app.data.preferences

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A reminder found in a capture. Status: suggested → scheduled | dismissed. */
data class KeepReminder(
    val id: Long,
    val title: String,
    val atMillis: Long,
    val kind: String,
    val memoryId: Long,
    val status: String = "suggested",
    val notifyAt: Long = 0L,
    /** False when only a date was found (e.g. a poster without a show time). */
    val hasTime: Boolean = true,
) {
    /** Date-only reminders stay visible for the whole day. */
    fun isUpcoming(now: Long = System.currentTimeMillis()) =
        status != "dismissed" && atMillis + (if (hasTime) 0L else 15L * 60 * 60 * 1000) > now
}

/**
 * The same thing to remember, found twice: a bank SMS, its email and the statement can each say "pay your credit
 * card bill by 8 Dec". Twins are live reminders on the same day about the same subject. Pure, unit-tested.
 */
object ReminderTwins {
    private fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

    fun twins(a: KeepReminder, b: KeepReminder): Boolean =
        a.id != b.id && a.status != "dismissed" && b.status != "dismissed" &&
            day(a.atMillis) == day(b.atMillis) && com.keepsakeai.app.calendar.SettledEvents.sameSubject(a.title, b.title)

    /** [old] was dismissed and [new] is the same thing on the same day: keep it dismissed. */
    fun dismissedTwin(old: KeepReminder, new: KeepReminder): Boolean =
        old.id != new.id && old.status == "dismissed" && day(old.atMillis) == day(new.atMillis) &&
            com.keepsakeai.app.calendar.SettledEvents.sameSubject(old.title, new.title)

    /** One card per thing: of a set of twins, the one with a reminder set wins, then the earliest found. */
    fun collapse(list: List<KeepReminder>): List<KeepReminder> {
        val kept = mutableListOf<KeepReminder>()
        list.sortedWith(compareBy<KeepReminder> { if (it.status == "scheduled") 0 else 1 }.thenBy { it.id }).forEach { r ->
            if (kept.none { twins(it, r) }) kept += r
        }
        return list.filter { r -> kept.any { it.id == r.id } }
    }
}

/** Reminders live in preferences (no database migration needed). */
class ReminderStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.applicationContext.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    fun all(): List<KeepReminder> = runCatching {
        val arr = JSONArray(prefs.getString("items", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            KeepReminder(
                o.getLong("id"), o.getString("title"), o.getLong("at"), o.optString("kind", "event"),
                o.optLong("memoryId"), o.optString("status", "suggested"), o.optLong("notifyAt"), o.optBoolean("hasTime", true)
            )
        }
    }.getOrDefault(emptyList())

    private fun save(items: List<KeepReminder>) {
        val arr = JSONArray()
        // Keep things tidy: drop anything more than 30 days past.
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        items.filter { it.atMillis > cutoff }.takeLast(200).forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("at", it.atMillis).put("kind", it.kind)
                .put("memoryId", it.memoryId).put("status", it.status).put("notifyAt", it.notifyAt).put("hasTime", it.hasTime))
        }
        prefs.edit().putString("items", arr.toString()).apply()
        com.keepsakeai.app.widget.GlanceRefresh.soon(appContext)
    }

    /**
     * Saves [r] unless a twin is already there, and returns the reminder that now stands for it. A new one with a
     * reminder set replaces a twin that was only suggested; otherwise the twin stays and [r] is dropped.
     * Something you already dismissed stays dismissed: a later SMS, email or re-read of the same thing on the same
     * day doesn't bring it back (unless [force], for a reminder you set yourself). Updating the same id always saves.
     */
    fun add(r: KeepReminder, force: Boolean = false): KeepReminder {
        val items = all()
        if (!force && items.none { it.id == r.id }) {
            items.firstOrNull { ReminderTwins.dismissedTwin(it, r) }?.let { return it }
        }
        val twin = items.firstOrNull { ReminderTwins.twins(it, r) }
        return when {
            items.any { it.id == r.id } || twin == null -> { save(items.filterNot { it.id == r.id } + r); r }
            r.status == "scheduled" && twin.status != "scheduled" -> { save(items.filterNot { it.id == twin.id } + r); r }
            else -> twin
        }
    }

    /** Saves [r] and takes away its twins (for a to-do's own reminder). Returns the twins removed. */
    fun replaceTwins(r: KeepReminder): List<KeepReminder> {
        val items = all()
        val gone = items.filter { ReminderTwins.twins(it, r) }
        save(items.filterNot { it.id == r.id || it in gone } + r)
        return gone
    }
    fun update(id: Long, f: (KeepReminder) -> KeepReminder) = save(all().map { if (it.id == id) f(it) else it })
    fun remove(id: Long) = save(all().filterNot { it.id == id })
}
