package com.keepsakeai.app.calendar

import android.content.Context
import android.provider.CalendarContract
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.app.data.preferences.TodoStore
import org.json.JSONObject

/**
 * Brings what you do in the phone calendar back into trove. A trove reminder (or dated to-do) is linked to the
 * calendar event for the same thing on the same day. Then:
 *  - event deleted from the calendar → the reminder is dismissed and a linked to-do is ticked off;
 *  - the event's alert dismissed in the calendar → the reminder is dismissed (no more nudges).
 * Google Tasks ticked in Google Calendar aren't visible to other apps, so those can't be followed.
 */
object CalendarSync {
    private const val PREFS = "calendar_sync"
    private const val DAY = 86_400_000L

    /** What changed, for a status line. */
    data class Outcome(val dismissed: Int, val ticked: Int)

    /** Pure: which live reminder each event stands for (same day, same subject). */
    fun links(reminders: List<KeepReminder>, events: List<CalEvent>): Map<Long, Long> {
        val out = HashMap<Long, Long>()
        reminders.filter { it.status != "dismissed" }.forEach { r ->
            events.firstOrNull { e -> sameDay(e.begin, r.atMillis) && SettledEvents.sameSubject(e.title, r.title) }
                ?.let { out[r.id] = it.id }
        }
        return out
    }

    private fun sameDay(a: Long, b: Long): Boolean {
        val z = java.time.ZoneId.systemDefault()
        return java.time.Instant.ofEpochMilli(a).atZone(z).toLocalDate() == java.time.Instant.ofEpochMilli(b).atZone(z).toLocalDate()
    }

    private fun load(context: Context): MutableMap<Long, Long> = runCatching {
        val o = JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("links", "{}") ?: "{}")
        o.keys().asSequence().associate { it.toLong() to o.getLong(it) }.toMutableMap()
    }.getOrDefault(mutableMapOf())

    private fun save(context: Context, links: Map<Long, Long>) {
        val o = JSONObject()
        links.forEach { (k, v) -> o.put(k.toString(), v) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("links", o.toString()).apply()
    }

    /** True / false when the calendar answered, null when it couldn't be asked. */
    private fun eventExists(context: Context, eventId: Long): Boolean? = runCatching {
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI, arrayOf(CalendarContract.Events._ID, CalendarContract.Events.STATUS),
            "${CalendarContract.Events._ID} = ? AND ${CalendarContract.Events.DELETED} = 0", arrayOf(eventId.toString()), null
        )?.use { c -> c.moveToFirst() && c.getInt(1) != CalendarContract.Events.STATUS_CANCELED }
    }.getOrNull()

    /** Events whose alert was dismissed in the calendar. */
    private fun alertDismissed(context: Context, eventIds: Collection<Long>): Set<Long> = runCatching {
        if (eventIds.isEmpty()) return emptySet()
        val out = HashSet<Long>()
        context.contentResolver.query(
            CalendarContract.CalendarAlerts.CONTENT_URI, arrayOf(CalendarContract.CalendarAlerts.EVENT_ID),
            "${CalendarContract.CalendarAlerts.STATE} = ${CalendarContract.CalendarAlerts.STATE_DISMISSED} AND " +
                "${CalendarContract.CalendarAlerts.EVENT_ID} IN (${eventIds.joinToString(",")})", null, null
        )?.use { c -> while (c.moveToNext()) out += c.getLong(0) }
        out
    }.getOrDefault(emptySet())

    /** Links new pairs, then follows calendar changes for linked ones. Safe to call often. */
    fun run(context: Context): Outcome {
        if (!CalendarReader.hasPermission(context)) return Outcome(0, 0)
        val store = ReminderStore(context)
        val all = store.all()
        val now = System.currentTimeMillis()
        val live = all.filter { it.status != "dismissed" && it.atMillis > now - 2 * DAY }
        val links = load(context)
        // Forget links for reminders that are gone or already dismissed.
        links.keys.retainAll(live.map { it.id }.toSet())
        val events = CalendarReader.events(context, now - 2 * DAY, now + 60 * DAY)
        links.putAll(links(live.filter { it.id !in links }, events))

        var dismissed = 0
        var ticked = 0
        val todos = TodoStore(context)
        val dismissedAlerts = alertDismissed(context, links.values.toSet())
        links.toList().forEach { (rid, eid) ->
            val deleted = eventExists(context, eid) == false
            if (!deleted && eid !in dismissedAlerts) return@forEach
            val r = live.firstOrNull { it.id == rid } ?: return@forEach
            runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(context, rid) }
            store.update(rid) { it.copy(status = "dismissed", notifyAt = 0L) }
            dismissed++
            if (deleted) todos.all().filter { !it.done && (it.id == rid || SettledEvents.sameSubject(it.text, r.title)) }
                .forEach { todos.toggle(it.id); ticked++ }
            links.remove(rid)
        }
        save(context, links)
        return Outcome(dismissed, ticked)
    }
}
