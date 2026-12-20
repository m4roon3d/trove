package com.keepsakeai.app

import com.keepsakeai.app.agent.YearWrap
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.data.local.MemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class YearWrapTest {
    private val z = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int) = LocalDateTime.of(y, m, d, h, 0).atZone(z).toInstant().toEpochMilli()
    private var id = 1L
    private fun card(title: String, t: Long, tags: String = "") = MemoryEntity(id = id++, title = title, aiSummary = "lunch", rawContent = "",
        collectionName = "Journal", source = CaptureSource.CAMERA_SCAN, tagsCsv = tags, photoUrisCsv = "file:///a$id.jpg,file:///b$id.jpg,file:///c$id.jpg", createdAt = t, lat = 12.9, lng = 77.5)

    @Test fun windowIsLateDecemberToEarlyJanuary() {
        assertEquals(2026, YearWrap.yearFor(LocalDate.of(2026, 12, 26)))
        assertEquals(2026, YearWrap.yearFor(LocalDate.of(2027, 1, 5)))
        assertNull(YearWrap.yearFor(LocalDate.of(2026, 12, 20)))
        assertNull(YearWrap.yearFor(LocalDate.of(2027, 1, 8)))
    }

    @Test fun countsTheYear() {
        val cards = listOf(
            card("Lunch at Jollygunj", at(2026, 3, 1, 13), "with Ravi"),
            card("Dinner at Jollygunj", at(2026, 8, 9, 20), "with Ravi,loved it"),
            card("Coffee at Beanlore", at(2026, 8, 20, 10), "with Meera"),
            card("Old lunch", at(2025, 12, 30, 13)),
        )
        val pays = listOf(
            ExpenseEntity(merchant = "Jollygunj", amount = 1800.0, category = "Food", timestamp = at(2026, 3, 1, 15)),
            ExpenseEntity(merchant = "IndiGo", amount = 9000.0, category = "Travel", timestamp = at(2026, 5, 1, 9)),
            ExpenseEntity(merchant = "Self", amount = 50000.0, category = "Other", timestamp = at(2026, 6, 1, 9), type = "TRANSFER"),
        )
        val intents = listOf(IntentEntity(id = 1, dedupeKey = "a", kind = "watch", subject = "Dune", status = "done", updatedAt = at(2026, 4, 2, 20)))
        val f = YearWrap.facts(2026, cards, pays, intents, z)
        assertEquals(3, f.saved)
        assertEquals("Jollygunj" to 2, f.topPlaces.first())
        assertEquals("Ravi" to 2, f.people.first())
        assertEquals("August", f.busiestMonth)
        assertEquals(10800L, f.spent)
        assertEquals(1, f.done)
        assertTrue(YearWrap.text(f, "A good year.", listOf("one")).contains("Out most with: Ravi, Meera"))
    }
}
