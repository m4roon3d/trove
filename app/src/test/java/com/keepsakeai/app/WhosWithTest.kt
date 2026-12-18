package com.keepsakeai.app

import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.places.Together
import com.keepsakeai.app.places.WhosWith
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhosWithTest {
    private val h = 3_600_000L
    private val t0 = 1_800_000_000_000L
    private var id = 1L
    private fun card(title: String, at: Long, tags: String = "") = MemoryEntity(id = id++, title = title, aiSummary = "lunch and desserts",
        rawContent = "", collectionName = "Journal", source = CaptureSource.CAMERA_SCAN, tagsCsv = tags, photoUrisCsv = "file:///p$id.jpg",
        createdAt = at, lat = 12.9069, lng = 77.598)

    private val outing = listOf(card("Lunch at Jollygunj", t0), card("Desserts at Jollygunj", t0 + h))
    private val older = listOf(card("Coffee at Beanlore", t0 - 30 * h, "with Ravi"), card("Bun at Beanlore", t0 - 29 * h, "with Ravi,with Asha"))
    private val events = listOf(CalEvent(9, "Lunch with Meera Iyer", t0 - h / 2, t0 + h, false))

    @Test fun asksOnceForAnUnnamedOuting() {
        val ask = WhosWith.pending(outing + older, outing + older, events, emptySet(), t0 + 2 * h)!!
        assertEquals("Jollygunj", ask.outing.venue)
        assertEquals(listOf("Meera Iyer", "Ravi", "Asha"), ask.suggestions)
        assertNull(WhosWith.pending(outing, outing, events, setOf(ask.key), t0 + 2 * h))     // skipped
        assertNull(WhosWith.pending(outing, outing, events, emptySet(), t0 + 10 * 60_000))   // still there
        assertNull(WhosWith.pending(outing, outing, events, emptySet(), t0 + 60 * h))        // too long ago
    }

    @Test fun namedOrSoloOutingsAreDone() {
        val named = WhosWith.tagged(outing, listOf("Asha", "Ravi"))
        assertTrue(named.all { Together.people(it) == listOf("Asha", "Ravi") })
        assertNull(WhosWith.pending(named, named, events, emptySet(), t0 + 2 * h))
        val solo = WhosWith.tagged(outing, emptyList())
        assertTrue(solo.all { "just me" in it.tagsCsv })
        assertNull(WhosWith.pending(solo, solo, events, emptySet(), t0 + 2 * h))
    }
}
