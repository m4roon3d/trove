package com.keepsakeai.app

import com.keepsakeai.app.agenda.Agenda
import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.Todo
import com.keepsakeai.app.travel.Trips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AgendaTest {
    private val z = ZoneId.of("Asia/Kolkata")
    private val d0 = LocalDate.of(2026, 12, 16)
    private fun at(day: Int, h: Int, m: Int = 0) = d0.plusDays(day.toLong()).atTime(h, m).atZone(z).toInstant().toEpochMilli()

    private val events = listOf(
        CalEvent(1, "Standup", at(0, 10), at(0, 10, 30), false, location = "https://meet.google.com/abc-defg-hij"),
        CalEvent(2, "Dinner with Asha", at(0, 19, 30), at(0, 21), false),
        CalEvent(3, "Pay BESCOM electricity bill", at(1, 0), at(2, 0), true),
    )
    private val reminders = listOf(
        KeepReminder(10, "BESCOM electricity bill", at(1, 9), "due", 0L, hasTime = false),     // same as event 3
        KeepReminder(11, "Credit card bill due", at(1, 9), "due", 5L, hasTime = false),
        KeepReminder(12, "Passport ends", at(3, 9), "expiry", 6L, hasTime = false),
        KeepReminder(13, "Old thing", at(1, 9), "due", 0L, status = "dismissed"),
        KeepReminder(20, "Call plumber", at(2, 11), "task", 0L),                             // the to-do's own reminder
    )
    private val todos = listOf(Todo(20, "Call plumber", due = at(2, 11)), Todo(21, "Done already", due = at(2, 9), done = true))
    private val intents = listOf(
        IntentEntity(id = 30, dedupeKey = "a", kind = "book", subject = "Book Yercaud stay", dueAt = at(2, 9)),
        IntentEntity(id = 31, dedupeKey = "b", kind = "pay_bill", subject = "Credit card bill", dueAt = at(1, 9)),  // covered by reminder 11
    )
    private val trips = listOf(Trips.Trip(40, "Yercaud", d0.plusDays(3), d0.plusDays(4)))

    private val days = Agenda.build(d0, 7, events, reminders, todos, intents, trips, emptyList(), z)

    @Test fun eachThingOnceOnItsDay() {
        assertEquals(listOf("Standup", "Dinner with Asha"), days[0].items.map { it.title })
        assertEquals(Agenda.Kind.MEETING, days[0].items[0].kind)
        assertEquals(listOf("Pay BESCOM electricity bill", "Credit card bill due"), days[1].items.map { it.title })
        assertEquals(listOf("Call plumber", "Book Yercaud stay"), days[2].items.map { it.title }.sorted().reversed().sorted().let { listOf("Call plumber", "Book Yercaud stay").filter { t -> t in it } })
        assertEquals(2, days[2].items.size)
        assertEquals(Agenda.Kind.TODO, days[2].items.first { it.title == "Call plumber" }.kind)
        assertEquals(Agenda.Kind.EXPIRY, days[3].items.single().kind)
    }

    @Test fun eveningsTripsAndTicks() {
        assertFalse(days[0].freeEvening)          // dinner 7:30pm
        assertTrue(days[1].freeEvening)           // all-day event doesn't count
        assertEquals("Yercaud", days[3].trip)
        assertEquals("Yercaud", days[4].trip)
        assertTrue(days[1].items.first { it.reminderId == 11L }.tickable)
        assertFalse(days[0].items.first().tickable)
        assertTrue(days[2].items.all { it.tickable })
    }
}
