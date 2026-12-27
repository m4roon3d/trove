package com.keepsakeai.app

import com.keepsakeai.app.data.preferences.Entity
import com.keepsakeai.app.people.EatCompany
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EatCompanyTest {
    private fun person(name: String, mentions: Int, contact: String? = null) =
        Entity(name, "person", memoryIds = (1L..mentions).toList(), contact = contact)

    @Test fun shortNameSkipsInitialsAndFixesCase() {
        assertEquals("Ramanan", EatCompany.shortName("RAMANAN S V"))
        assertEquals("Ramanan", EatCompany.shortName("S V Ramanan"))
        assertEquals("Ramanan", EatCompany.shortName("S. V. Ramanan"))
        assertEquals("Priya", EatCompany.shortName("Dr. Priya Rao"))
        assertEquals("McKenzie", EatCompany.shortName("McKenzie Lee"))
        assertNull(EatCompany.shortName("S V"))
    }

    @Test fun selfMatchesEveryFormOfTheUsersName() {
        val me = listOf("Ramanan S V")
        assertTrue(EatCompany.isSelf("RAMANAN S V", me))
        assertTrue(EatCompany.isSelf("S V Ramanan", me))
        assertTrue(EatCompany.isSelf("Ramanan", me))
        assertFalse(EatCompany.isSelf("Bhavana Ramanan", me))
        assertFalse(EatCompany.isSelf("Bhavana", me))
        assertTrue(EatCompany.isSelf("Ramanan", listOf("ramanan.sv@okicici")))
    }

    @Test fun nameFromFact() {
        assertEquals("Ramanan S V", EatCompany.nameFromFact("User's full name is Ramanan S V."))
        assertNull(EatCompany.nameFromFact("Prefers window seats"))
    }

    /** The bug: the user's own name, split up, filled the "who's coming" chips. */
    @Test fun usualLeavesOutTheUserAndInitials() {
        val people = listOf(
            person("RAMANAN S V", 30, contact = "me"),
            person("S V Ramanan", 12),
            person("Ramanaa", 8),
            person("Bhavana", 6, contact = "b"),
        )
        val got = EatCompany.usual(emptyList(), people, selfNames = listOf("Ramanan S V"), skipped = emptySet())
        assertEquals(listOf("Ramanaa", "Bhavana"), got)
        val marked = EatCompany.usual(emptyList(), people, selfNames = listOf("Ramanan S V", "Ramanaa"))
        assertEquals(listOf("Bhavana"), marked)
    }

    @Test fun outingCompanyComesFirstAndSkippedNamesStayOff() {
        val people = listOf(person("Ravi Kumar", 20), person("Bhavana", 6))
        val got = EatCompany.usual(listOf("Meera", "Meera", "Bhavana"), people, selfNames = emptyList(), skipped = setOf("ravi"))
        assertEquals(listOf("Meera", "Bhavana"), got)
    }

    @Test fun neverMoreThanFourAndNoRepeats() {
        val people = listOf("Anu Rao", "Bala", "Chitra", "Deepa", "Esha", "Farah").mapIndexed { i, n -> person(n, 10 - i) } + person("ANU K", 1)
        val got = EatCompany.usual(emptyList(), people, emptyList())
        assertEquals(4, got.size)
        assertEquals(got.size, got.map { it.lowercase() }.distinct().size)
    }
}
