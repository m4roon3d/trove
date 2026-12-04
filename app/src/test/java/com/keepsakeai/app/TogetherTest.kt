package com.keepsakeai.app

import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.places.Together
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TogetherTest {
    private fun m(id: Long, title: String, tags: String) =
        MemoryEntity(id = id, title = title, rawContent = "", aiSummary = "", collectionName = "Journal", source = CaptureSource.TEXT_NOTE, tagsCsv = tags)
    private fun ev(title: String, loc: String = "") = CalEvent(1, title, 0L, 3_600_000L, false, loc)

    @Test fun addAndRemovePeople() {
        val a = Together.withPerson(m(1, "Toit", "to try,bar"), "Arun Kumar")
        assertEquals(listOf("Arun Kumar"), Together.people(a))
        assertEquals(a, Together.withPerson(a, "arun kumar"))
        assertEquals(emptyList<String>(), Together.people(Together.withoutPerson(a, "Arun Kumar")))
    }

    @Test fun eventsMatchOnTheFirstNameAsAWord() {
        assertTrue(Together.mentions(ev("Dinner with Arun"), "Arun Kumar"))
        assertTrue(Together.mentions(ev("Catch-up", "Arun's place"), "Arun"))
        assertFalse(Together.mentions(ev("Arundhati's birthday"), "Arun"))
        assertFalse(Together.mentions(ev("Lunch with Al"), "Al"))   // too short to trust
    }

    @Test fun meetsListOpenPlansOnly() {
        val all = listOf(
            m(1, "Toit", "to try,bar,with Arun"),
            m(2, "Dune 3", "to watch,with Arun"),
            m(3, "Old place", "to try,with Arun,ticked off"),
            m(4, "Bowling", "to try,with Meera"),
        )
        val meets = Together.meets(listOf(ev("Dinner with Arun")), all)
        assertEquals(1, meets.size)
        assertEquals(listOf(1L, 2L), meets[0].items.map { it.id })
        assertTrue(Together.message(meets[0]).second.startsWith("On your list together: Toit, Dune 3"))
    }
}
