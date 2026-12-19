package com.keepsakeai.app

import com.keepsakeai.app.data.preferences.Entity
import com.keepsakeai.app.people.ContactMatch
import com.keepsakeai.app.people.PeopleNudges
import com.keepsakeai.app.people.PhoneContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ContactMatchTest {
    private val book = listOf(
        PhoneContact("k1", "Ravi Kumar", "+91 98450 12345"),
        PhoneContact("k2", "Meera Iyer"),
        PhoneContact("k3", "Meera S"),
        PhoneContact("k4", "Amma"),
    )

    @Test
    fun oneClearMatchLinks() {
        assertEquals("k1", (ContactMatch.match("Ravi", book) as ContactMatch.One).contact.key)
        assertEquals("k1", (ContactMatch.match("ravi kumar", book) as ContactMatch.One).contact.key)
        assertEquals("k4", (ContactMatch.match("Amma", book) as ContactMatch.One).contact.key)
    }

    @Test
    fun twoMeerasAskInstead() {
        val r = ContactMatch.match("Meera", book)
        assertTrue(r is ContactMatch.Many)
        assertEquals(listOf("k2", "k3"), (r as ContactMatch.Many).options.map { it.key })
    }

    @Test
    fun noGuessesForShortOrUnknownNames() {
        assertEquals(ContactMatch.None, ContactMatch.match("Ra", book))
        assertEquals(ContactMatch.None, ContactMatch.match("Ravindra", book))
    }

    @Test
    fun birthdaysAndWhatsAppNumbers() {
        assertEquals("05-17", ContactMatch.birthday("1990-05-17"))
        assertEquals("05-17", ContactMatch.birthday("--05-17"))
        assertEquals("05-17", ContactMatch.birthday("17/05/1990"))
        assertNull(ContactMatch.birthday("someday"))
        assertEquals("919845012345", ContactMatch.whatsAppNumber("+91 98450 12345"))
        assertEquals("919845012345", ContactMatch.whatsAppNumber("098450 12345"))
        assertNull(ContactMatch.whatsAppNumber("100"))
    }

    @Test
    fun contactBirthdayCountsForNudges() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = java.time.LocalDate.of(2026, 5, 15).atStartOfDay(utc.toZoneId()).toInstant().toEpochMilli()
        val ravi = Entity("Ravi Kumar", "person", contact = "k1", birthday = "05-17")
        val b = PeopleNudges.birthdays(listOf(ravi), now, 7, utc)
        assertEquals(1, b.size)
        assertEquals(2, b.first().daysAway)
        assertEquals(0L, b.first().memoryId)
    }
}
