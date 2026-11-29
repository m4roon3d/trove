package com.keepsakeai.app

import com.keepsakeai.app.cover.CoverPhotos
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.explore.Explorations
import com.keepsakeai.app.intents.IntentActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverPhotosTest {
    private fun mem(raw: String) = MemoryEntity(title = "t", rawContent = raw, aiSummary = "", collectionName = "Travel", source = CaptureSource.VOICE_MEMO)

    @Test
    fun tripCardAsksForItsDestination() {
        val raw = Explorations.setLookup("Planning Yercaud around 15 Dec", "29 Nov 2026", IntentActions.TRIP_PLAN, "Yercaud", "**Best time**: now")
        assertEquals("Yercaud", CoverPhotos.subject(mem(raw)))
    }

    @Test
    fun placeToTryToo() {
        val raw = Explorations.setLookup("try this", "29 Nov 2026", IntentActions.ON_MAPS, "Lalbagh", "[Google Maps](https://maps.google.com)")
        assertEquals("Lalbagh", CoverPhotos.subject(mem(raw)))
    }

    @Test
    fun otherCardsGetNoLookup() = assertNull(CoverPhotos.subject(mem("Just a note")))

    @Test
    fun titleMustShareAWord() {
        assertTrue(CoverPhotos.matches("Yercaud", "Yercaud"))
        assertTrue(CoverPhotos.matches("Lalbagh Botanical Garden", "Lalbagh"))
        assertFalse(CoverPhotos.matches("Koramangala", "Meghana Biryani"))
    }

    @Test
    fun picksTopMatchingPageWithAPhoto() {
        val json = """{"query":{"pages":{
            "1":{"title":"Salem district","index":2,"thumbnail":{"source":"https://upload.wikimedia.org/salem.jpg"}},
            "2":{"title":"Yercaud","index":1,"thumbnail":{"source":"https://upload.wikimedia.org/yercaud.jpg"}},
            "3":{"title":"Yercaud Lake","index":3}}}}"""
        assertEquals("https://upload.wikimedia.org/yercaud.jpg", CoverPhotos.pick(json, "Yercaud"))
        assertNull(CoverPhotos.pick(json, "Meghana Biryani"))
        assertNull(CoverPhotos.pick("{}", "Yercaud"))
    }

    @Test
    fun tripSpotsComeFromTheMapsLinks() {
        val plan = """
            **Don't miss**:
            - **Yercaud Lake**: boating [Google Maps](https://www.google.com/maps/search/?api=1&query=Yercaud+Lake%2C+Yercaud)
            - **Lady's Seat**: views [Google Maps](https://www.google.com/maps/search/?api=1&query=Lady%27s+Seat+Yercaud)
            - **Pagoda Point** [Google Maps](https://www.google.com/maps/search/?api=1&query=Pagoda+Point+and+Yercaud%2C+Tamil+Nadu)
            - again [Google Maps](https://www.google.com/maps/search/?api=1&query=Yercaud)
            **Getting there**: [Route](https://www.google.com/maps/dir/?api=1&origin=Bengaluru&destination=Yercaud)
        """.trimIndent()
        val raw = Explorations.setLookup("Plan Yercaud", "29 Nov 2026", IntentActions.TRIP_PLAN, "Yercaud", plan)
        val spots = CoverPhotos.tripSpots(mem(raw))
        assertEquals(listOf("Yercaud Lake", "Lady's Seat", "Pagoda Point"), spots.map { it.name })
        assertTrue(spots[0].mapsUrl.startsWith("https://www.google.com/maps/search/"))
    }

    @Test
    fun placePhotoMustMatchThePlaceNotTheTown() {
        assertFalse(CoverPhotos.matches("Yercaud", "Lady's Seat Yercaud", ignore = "Yercaud"))
        assertTrue(CoverPhotos.matches("Yercaud Lake", "Yercaud Lake", ignore = "Yercaud"))
    }
}
