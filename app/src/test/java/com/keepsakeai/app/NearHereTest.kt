package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.places.NearHere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NearHereTest {
    /** A saved place: its own spot. */
    private fun m(id: Long, lat: Double?, lng: Double?) = MemoryEntity(
        id = id, title = "t$id", rawContent = if (lat != null && lng != null) "Toit\n\nSpot: $lat, $lng (Toit)" else "", aiSummary = "",
        collectionName = "c", source = CaptureSource.TEXT_NOTE
    )

    @Test
    fun notesSavedHereAreNotPlacesHere() {
        val here = 12.9716 to 77.5946
        // Typed at home: the phone's location is home, but the note is about a Mac, not a place.
        val note = MemoryEntity(id = 9, title = "Looking for Apple Mac Machine", rawContent = "Looking for a Mac", aiSummary = "",
            collectionName = "c", source = CaptureSource.TEXT_NOTE, lat = 12.9716, lng = 77.5946)
        // A café saved from home, sitting 2 km away: near the café, not near home.
        val cafe = MemoryEntity(id = 10, title = "Lintoo Coffee", rawContent = "Spot: 12.99160, 77.59460 (Lintoo Coffee)", aiSummary = "",
            collectionName = "c", source = CaptureSource.TEXT_NOTE, lat = 12.9716, lng = 77.5946)
        assertEquals(emptyList<Long>(), NearHere.nearby(listOf(note, cafe), here.first, here.second).map { it.memory.id })
        assertEquals(listOf(10L), NearHere.nearby(listOf(note, cafe), 12.9917, 77.5946).map { it.memory.id })
    }

    @Test
    fun picksOnlyWithinRadiusNearestFirst() {
        val here = 12.9716 to 77.5946
        val list = listOf(
            m(1, 12.9726, 77.5946),   // ~110 m
            m(2, 12.9719, 77.5946),   // ~33 m
            m(3, 12.9916, 77.5946),   // ~2.2 km
            m(4, null, null)
        )
        assertEquals(listOf(2L, 1L), NearHere.nearby(list, here.first, here.second).map { it.memory.id })
    }

    @Test
    fun readsCoordinatesFromSavedText() {
        val p = NearHere.parseCoords("Taken: Sat 1 Nov 2026, 1:00 PM\nLocation: 12.97160, 77.59460 (near Indiranagar)")
        assertEquals(12.9716, p!!.first, 1e-6)
        assertEquals(77.5946, p.second, 1e-6)
        assertNull(NearHere.parseCoords("no place here"))
        assertNull(NearHere.parseCoords("Location: 123.0, 77.0"))
    }
}
