package com.keepsakeai.app

import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.calendar.CalendarSync
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.ReminderTwins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RemindersStayDismissedTest {
    private fun at(d: Int, h: Int = 9) = LocalDateTime.of(2026, 12, d, h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun r(id: Long, title: String, d: Int, status: String = "suggested") = KeepReminder(id, title, at(d), "due", 0L, status)

    @Test fun aDismissedReminderBlocksTheSameThingFoundAgain() {
        val old = r(1, "Pay credit card XX4417 bill", 20, "dismissed")
        assertTrue(ReminderTwins.dismissedTwin(old, r(2, "Pay credit card bill XX4417", 20)))
        assertFalse(ReminderTwins.dismissedTwin(old, r(3, "Pay credit card XX4417 bill", 21)))  // another day: next month's bill
        assertFalse(ReminderTwins.dismissedTwin(old, r(4, "Renew car insurance", 20)))          // something else
        assertFalse(ReminderTwins.dismissedTwin(r(5, "Pay credit card XX4417 bill", 20), r(6, "Pay credit card XX4417 bill", 20))) // not dismissed
    }

    @Test fun calendarEventsLinkToTheSameThingOnTheSameDay() {
        val reminders = listOf(r(1, "Pay electricity bill BESCOM", 18), r(2, "Dentist appointment", 19), r(3, "Old thing", 18, "dismissed"))
        val events = listOf(
            CalEvent(100, "BESCOM electricity bill", at(18), at(18) + 3_600_000, false),
            CalEvent(101, "Dentist appointment", at(20), at(20) + 3_600_000, false),  // different day
            CalEvent(102, "Old thing", at(18), at(18) + 3_600_000, false),
        )
        assertEquals(mapOf(1L to 100L), CalendarSync.links(reminders, events))
    }
}
