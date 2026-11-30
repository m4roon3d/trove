package com.keepsakeai.app

import com.keepsakeai.app.capture.GeoTag
import com.keepsakeai.app.capture.MediaBatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaBatchTest {
    private val t = 1_764_500_000_000L
    private val hour = 60 * 60 * 1000L
    // Two spots about 150 m apart, and one about 5 km away.
    private val here = GeoTag(12.90600, 77.58500, t, "Jayanagar")
    private val nextDoor = GeoTag(12.90730, 77.58520, t + 600_000)
    private val farAway = GeoTag(12.95000, 77.58500, t + hour)

    @Test fun earliestLocatedPhotoSetsThePlace() =
        assertEquals(here, MediaBatch.groupSpot(listOf(null, nextDoor, GeoTag(null, null, t + 5), here)))

    @Test fun nearbyAndNoGpsPhotosShareThePlace() {
        assertTrue(MediaBatch.metres(here.lat!!, here.lng!!, nextDoor.lat!!, nextDoor.lng!!) < 200)
        assertTrue(MediaBatch.sameOuting(nextDoor, here))
        assertTrue(MediaBatch.sameOuting(GeoTag(null, null, t + 2 * hour), here))   // no GPS, same evening
        assertTrue(MediaBatch.sameOuting(null, here))                                   // forwarded: nothing to go on
        assertFalse(MediaBatch.sameOuting(farAway, here))
        assertFalse(MediaBatch.sameOuting(GeoTag(null, null, t + 30 * hour), here))   // a different day
    }

    @Test fun placeForKeepsEachPhotosOwnTime() {
        val p = MediaBatch.placeFor(nextDoor, here)!!
        assertEquals(here.lat, p.lat)
        assertEquals("Jayanagar", p.place)
        assertEquals(nextDoor.takenAt, p.takenAt)
        assertEquals(farAway, MediaBatch.placeFor(farAway, here))
    }

    @Test fun albumTextNamesEveryItem() {
        val s = MediaBatch.albumText(listOf("Menu: filter coffee 60", "", "Video · 0:12 (three frames)"), videos = 1)
        assertTrue(s.startsWith("Album: 2 photos and 1 video shared together."))
        assertTrue(s.contains("Item 2: (no text)"))
    }
}
