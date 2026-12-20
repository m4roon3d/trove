package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.preferences.Entity
import com.keepsakeai.app.people.KeepInTouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class KeepInTouchTest {
    private val z = ZoneId.of("Asia/Kolkata")
    private fun day(s: String) = LocalDate.parse(s).atTime(19, 0).atZone(z).toInstant().toEpochMilli()
    private var id = 1L
    private fun out(d: String, with: String) = MemoryEntity(id = id++, title = "Dinner", rawContent = "", aiSummary = "", collectionName = "Journal",
        source = CaptureSource.CAMERA_SCAN, tagsCsv = "with $with", createdAt = day(d))

    private val ravi = Entity("Ravi Kumar", "person", contact = "k1", phone = "9845012345")
    private val meera = Entity("Meera", "person")
    private val cards = listOf(
        out("2026-08-01", "Ravi"), out("2026-08-15", "Ravi"), out("2026-08-29", "Ravi"), out("2026-09-12", "Ravi"),
        out("2026-11-20", "Meera"), out("2026-12-01", "Meera"), out("2026-12-10", "Meera"),
    )

    @Test fun nudgesSomeoneGoneQuiet() {
        val n = KeepInTouch.due(listOf(ravi, meera), cards, day("2026-12-20"), emptyMap(), z)!!
        assertEquals("Ravi Kumar", n.person.name)
        assertEquals(14L, n.usualGapDays)
        assertTrue(KeepInTouch.title(n).startsWith("📞 Call Ravi?"))
    }

    @Test fun skipsRecentNudgesAndRecentPeople() {
        assertNull(KeepInTouch.due(listOf(ravi, meera), cards, day("2026-12-20"), mapOf(ravi.key to day("2026-12-01")), z))
        assertNull(KeepInTouch.due(listOf(meera), cards, day("2026-12-20"), emptyMap(), z))
    }
}
