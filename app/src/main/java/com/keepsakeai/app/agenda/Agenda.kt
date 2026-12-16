package com.keepsakeai.app.agenda

import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.calendar.SettledEvents
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.Todo
import com.keepsakeai.app.travel.Trips
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * One list of your days: phone calendar events, trove reminders, bills, dated to-dos and intents, trips and
 * renewals, each thing once, with the day's weather and whether the evening is free. Pure and unit-tested.
 */
object Agenda {
    enum class Kind(val icon: String) {
        MEETING("🎥"), EVENT("📅"), BILL("💳"), REMINDER("⏰"), TODO("☑️"), INTENT("🎯"), EXPIRY("🪪"), TRIP("🧳")
    }

    data class Item(
        val key: String,
        val kind: Kind,
        val title: String,
        val sub: String = "",
        /** Start time, or null for things with only a date. */
        val at: Long? = null,
        val end: Long? = null,
        val done: Boolean = false,
        val eventId: Long? = null,
        val reminderId: Long? = null,
        val todoId: Long? = null,
        val intentId: Long? = null,
        val memoryId: Long? = null,
        val link: String? = null,
    ) {
        /** Can be ticked off here. */
        val tickable get() = todoId != null || intentId != null || (reminderId != null && kind != Kind.EVENT && kind != Kind.MEETING)
    }

    data class Day(
        val date: LocalDate, val items: List<Item>, val freeEvening: Boolean,
        val weather: com.keepsakeai.app.weather.Day? = null, val trip: String? = null,
    ) {
        val busy get() = items.count { !it.done }
    }

    private fun dateOf(ms: Long, z: ZoneId) = Instant.ofEpochMilli(ms).atZone(z).toLocalDate()

    fun build(
        today: LocalDate, days: Int,
        events: List<CalEvent>, reminders: List<KeepReminder>, todos: List<Todo>, intents: List<IntentEntity>,
        trips: List<Trips.Trip>, weather: List<com.keepsakeai.app.weather.Day>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Day> {
        val range = (0 until days).map { today.plusDays(it.toLong()) }
        val byDay = range.associateWith { mutableListOf<Item>() }
        fun add(d: LocalDate, i: Item) { byDay[d]?.add(i) }

        // Calendar events (an all-day event over several days shows on each).
        events.forEach { e ->
            val meet = e.meetingLink()
            val first = dateOf(e.begin, zone)
            val last = if (e.allDay) dateOf(e.end - 1, zone) else first
            var d = first
            while (!d.isAfter(last)) {
                add(d, Item("ev:${e.id}:$d", if (meet != null) Kind.MEETING else Kind.EVENT, e.title,
                    listOf(e.location, e.calendar).filter { it.isNotBlank() }.joinToString(" · "),
                    at = if (e.allDay) null else e.begin, end = if (e.allDay) null else e.end, eventId = e.id, link = meet))
                d = d.plusDays(1)
            }
        }

        // To-dos with a due date (their reminder shares the id, so it's left out below).
        val todoIds = HashSet<Long>()
        todos.filter { it.due != null && !it.done }.forEach { t ->
            todoIds += t.id
            add(dateOf(t.due!!, zone), Item("todo:${t.id}", Kind.TODO, t.text, at = null, todoId = t.id, memoryId = t.memoryId))
        }

        // trove reminders, unless the calendar or a to-do already has the same thing that day.
        reminders.filter { it.status != "dismissed" && it.id !in todoIds }.forEach { r ->
            val d = dateOf(r.atMillis, zone)
            val dup = byDay[d]?.any { it.eventId != null && SettledEvents.sameSubject(it.title, r.title) } == true
            if (dup) return@forEach
            val kind = when (r.kind) { "expiry" -> Kind.EXPIRY; "due" -> Kind.BILL; "event" -> Kind.EVENT; else -> Kind.REMINDER }
            add(d, Item("rem:${r.id}", kind, r.title, at = if (r.hasTime) r.atMillis else null, reminderId = r.id,
                memoryId = r.memoryId.takeIf { it > 0 }))
        }

        // Open intents with a due date that nothing above already covers.
        intents.filter { it.status == "open" && it.dueAt != null }.forEach { i ->
            val d = dateOf(i.dueAt!!, zone)
            val dup = byDay[d]?.any { SettledEvents.sameSubject(it.title, i.subject) || it.title.contains(i.subject, true) } == true
            if (!dup) add(d, Item("int:${i.id}", Kind.INTENT, i.subject, i.person?.let { "with $it" } ?: i.place.orEmpty(), intentId = i.id, memoryId = i.memoryId))
        }

        return range.map { d ->
            val items = byDay[d].orEmpty().sortedWith(compareBy<Item> { it.at != null }.thenBy { it.at ?: 0L }.thenBy { it.kind.ordinal })
            val evening = d.atTime(18, 0).atZone(zone).toInstant().toEpochMilli() to d.atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
            val free = items.none { it.eventId != null && it.at != null && it.at < evening.second && (it.end ?: it.at) > evening.first }
            val trip = trips.firstOrNull { t -> t.start != null && t.end != null && !d.isBefore(t.start) && !d.isAfter(t.end) }
            Day(d, items, free, weather.firstOrNull { it.date == d }, trip?.destination)
        }
    }
}
