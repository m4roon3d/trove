package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.explore.TasteProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteProfileTest {
    private var id = 1L
    private fun meal(title: String, summary: String, tags: String = "") =
        MemoryEntity(id = id++, title = title, aiSummary = summary, rawContent = "Location: 12.9, 77.5", collectionName = "Journal", source = CaptureSource.CAMERA_SCAN, tagsCsv = tags, photoUrisCsv = "file:///a.jpg")

    private val cards = listOf(
        meal("Savoury Bun at Beanlore Jayanagar", "bun with filter coffee at Beanlore Coffee Roasters", "loved it"),
        meal("Latte at Beanlore Jayanagar", "a cappuccino and filter coffee", ""),
        meal("Bengali Desserts at Jollygunj in JP Nagar", "Bengali sweets and ice cream", "desserts,bengali sweets"),
        meal("Lunch Spread in Jollygunj, JP Nagar", "vegetarian lunch, Bengali thali", "loved it"),
        meal("Sushi at Harima", "sushi and ramen at a Japanese restaurant", "not again"),
        MemoryEntity(id = 99, title = "Passport scan", aiSummary = "document", rawContent = "", collectionName = "Documents", source = CaptureSource.CAMERA_SCAN),
    )

    @Test fun learnsLikesAvoidsAndRegulars() {
        val p = TasteProfile.build(cards)
        assertEquals(5, p.meals)
        assertTrue(p.likes.containsAll(listOf("filter coffee", "bengali")))
        assertTrue("coffee" !in p.likes)                       // folded into filter coffee
        assertTrue(p.avoid.containsAll(listOf("sushi", "ramen", "japanese")))
        assertEquals("Beanlore Jayanagar" to 2, p.regulars.first())
        assertTrue(TasteProfile.line(p).startsWith("Food & drink taste (from 5 meals out): likes "))
    }

    @Test fun marksExcludeEachOther() {
        val m = meal("X at Y", "coffee", "coffee")
        val loved = TasteProfile.withMark(m, TasteProfile.LOVED)
        assertTrue(TasteProfile.loved(loved))
        val nope = TasteProfile.withMark(loved, TasteProfile.NOT_AGAIN)
        assertTrue(TasteProfile.notAgain(nope) && !TasteProfile.loved(nope))
        assertEquals("coffee", TasteProfile.withMark(nope, null).tagsCsv)
        assertEquals("", TasteProfile.line(TasteProfile.build(emptyList())))
    }
}
