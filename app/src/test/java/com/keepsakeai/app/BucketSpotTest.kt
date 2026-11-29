package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.explore.Explorations
import com.keepsakeai.app.intents.IntentActions
import com.keepsakeai.app.places.BucketList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BucketSpotTest {
    private fun card(extra: String, lat: Double? = 12.9) = MemoryEntity(
        title = "Indian Tiffin Company", aiSummary = "", collectionName = "Journal", source = CaptureSource.TEXT_NOTE, tagsCsv = "to try,food",
        rawContent = Explorations.setLookup("want to eat at Indian Tiffin Company\n$extra", "29 Nov 2026", IntentActions.ON_MAPS, "Indian Tiffin Company", "[Google Maps](https://maps.google.com)"),
        lat = lat, lng = lat?.let { 77.58 }
    )

    @Test fun whereYouSavedItIsNotTheSpot() {
        val m = card("Location: 12.90612, 77.58521 (near J. P. Nagar)")
        assertNull(BucketList.spot(m))
        assertEquals(emptyList<MemoryEntity>(), BucketList.placesToWatch(listOf(m)))
    }

    @Test fun spotLineIsTheSpot() {
        val raw = BucketList.withSpot(card("").rawContent, 12.91, 77.59, "Indian Tiffin Company, JP Nagar")
        val m = card("").copy(rawContent = raw)
        assertEquals(12.91 to 77.59, BucketList.spot(m))
        assertEquals(1, BucketList.placesToWatch(listOf(m)).size)
        // Moving the pin replaces the line rather than adding another.
        val moved = BucketList.withSpot(raw, 12.95, 77.6, "JP Nagar 2nd Phase")
        assertEquals(1, Regex("(?m)^Spot: ").findAll(moved).count())
        assertEquals(12.95 to 77.6, BucketList.spot(m.copy(rawContent = moved)))
    }

    @Test fun olderCardsGeocodedToThePlaceStillWork() =
        assertEquals(12.9101 to 77.5902, BucketList.spot(card("Location: 12.91010, 77.59020 (near Indian Tiffin Company)")))
}
