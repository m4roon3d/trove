package com.keepsakeai.app

import com.keepsakeai.app.ai.PlaceMarkers
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.places.BucketList
import com.keepsakeai.app.places.Releases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReleasesTest {
    private val fri = LocalDate.of(2026, 12, 18)
    private fun rel(sent: Set<String> = emptySet(), where: String = "theatres") = Releases.Release(1, "Dune 3", fri, where, sent)

    @Test
    fun releaseMarkerBecomesALineAndADate() {
        val (text, found) = Releases.extract("**What it is**: sci-fi.\n[[release: 2026-12-18 | theatres]]")
        assertEquals(fri to "theatres", found)
        assertTrue(text.contains("**Releases**: Fri 18 Dec 2026 in theatres."))
        assertTrue(!text.contains("[["))
    }

    @Test
    fun noMarkerNoDate() = assertNull(Releases.extract("Streaming on Netflix").second)

    @Test
    fun remindsTheDayBeforeAndOnTheDay() {
        assertEquals("eve", Releases.due(rel(), fri.minusDays(1)))
        assertEquals("day", Releases.due(rel(setOf("eve")), fri))
        assertEquals("day", Releases.due(rel(), fri.plusDays(2)))   // phone slept: still tells you
        assertNull(Releases.due(rel(setOf("eve", "day")), fri))
        assertNull(Releases.due(rel(), fri.minusDays(3)))
        assertNull(Releases.due(rel(), fri.plusDays(3)))
    }

    @Test
    fun streamingMessageNamesTheService() =
        assertEquals("Dune 3 is now on Netflix", Releases.message(rel(where = "Netflix"), "day").first)

    @Test
    fun showtimesMarkerBecomesLinks() {
        val t = PlaceMarkers.parse("**In theatres**: [[showtimes: Dune 3]]").text
        assertTrue(t.contains("[Showtimes near you](https://www.google.com/search?q=Dune%203%20showtimes)"))
        assertTrue(t.contains("[BookMyShow](https://in.bookmyshow.com/)"))
    }

    @Test
    fun nudgeLineFollowsTheKind() {
        fun m(tags: String) = MemoryEntity(title = "x", rawContent = "", aiSummary = "", collectionName = "Journal", source = CaptureSource.TEXT_NOTE, tagsCsv = tags)
        assertEquals("On your list to try. Fancy a drink?", BucketList.nudgeLine(m("to try,bar")))
        assertEquals("It's on your bucket list. Fancy ticking it off today?", BucketList.nudgeLine(m("to try")))
    }
}
