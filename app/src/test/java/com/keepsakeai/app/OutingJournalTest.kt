package com.keepsakeai.app

import com.keepsakeai.app.agent.OutingJournal
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutingJournalTest {
    private val h = 3_600_000L
    private val t0 = 1_800_000_000_000L
    private var id = 1L
    private fun card(title: String, summary: String, at: Long, lat: Double = 12.9069, lng: Double = 77.5980, photos: Int = 1, tags: String = "") = MemoryEntity(
        id = id++, title = title, aiSummary = summary, rawContent = "", collectionName = "Journal", source = CaptureSource.CAMERA_SCAN,
        tagsCsv = tags, photoUrisCsv = List(photos) { "file:///p$id-$it.jpg" }.joinToString(","), createdAt = at, lat = lat, lng = lng,
    )

    private val cards = listOf(
        card("Lunch Spread in Jollygunj, JP Nagar", "vegetarian lunch, paneer tikka", t0, tags = "with Asha"),
        card("Bengali Desserts at Jollygunj in JP Nagar", "Bengali sweets and ice cream", t0 + h),
        card("Decor at Jollygunj, J P Nagar", "retro murals at the cafe", t0 + 90 * 60_000),
        card("Savoury Bun at Beanlore Jayanagar", "baked bun and filter coffee", t0 + 26 * h, lat = 12.93, lng = 77.58),
        card("Passport scan", "document", t0 + h, photos = 1).copy(lat = null, lng = null),
    )

    @Test fun groupsPhotosFromOnePlaceAndTime() {
        val o = OutingJournal.outings(cards)
        assertEquals(1, o.size)                          // the lone Beanlore photo isn't an outing
        assertEquals(3, o[0].cards.size)
        assertEquals("Jollygunj", o[0].venue)
        assertEquals(listOf("Asha"), o[0].people)
        assertEquals(3, o[0].photos.size)
    }

    @Test fun oneAlbumOfThreeIsAnOuting() {
        assertEquals(1, OutingJournal.outings(listOf(card("Brunch at Third Wave", "coffee and eggs", t0, photos = 4))).size)
    }

    @Test fun findsWhatWasSpent() {
        val o = OutingJournal.outings(cards)[0]
        val pays = listOf(
            ExpenseEntity(merchant = "Swiggy", amount = 300.0, category = "Food", timestamp = t0 + 2 * h),
            ExpenseEntity(merchant = "JOLLYGUNJ FOODS", amount = 1840.0, category = "Food", timestamp = t0 + 2 * h),
            ExpenseEntity(merchant = "Jollygunj", amount = 999.0, category = "Food", timestamp = t0 + 30 * h),
        )
        assertEquals(1840.0, OutingJournal.spend(o, pays)!!.amount, 0.1)
        assertNull(OutingJournal.spend(o, emptyList()))
    }

    @Test fun readsAnswerAndBuildsText() {
        val (title, entry) = OutingJournal.parse("""{"title":"Sweet afternoon at Jollygunj","entry":"We had a lovely lunch and finished with baked rasgulla."}""")!!
        assertEquals("Sweet afternoon at Jollygunj", title)
        val o = OutingJournal.outings(cards)[0]
        val text = OutingJournal.text(o, entry, ExpenseEntity(merchant = "Jollygunj", amount = 1840.0, category = "Food"))
        assertTrue(text.contains("With: Asha") && text.contains("Spent: ₹1,840 at Jollygunj"))
        assertNull(OutingJournal.parse("nope"))
    }
}
