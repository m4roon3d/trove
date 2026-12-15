package com.keepsakeai.app

import com.keepsakeai.app.agent.MonthlyRecap
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.data.local.MemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class MonthlyRecapTest {
    private val z = ZoneId.of("Asia/Kolkata")
    private fun at(d: Int, h: Int, m: Int = 11) = LocalDateTime.of(2026, m, d, h, 0).atZone(z).toInstant().toEpochMilli()
    private var id = 1L
    private fun card(title: String, t: Long, tags: String = "") = MemoryEntity(id = id++, title = title, aiSummary = "lunch and desserts", rawContent = "",
        collectionName = "Journal", source = CaptureSource.CAMERA_SCAN, tagsCsv = tags, photoUrisCsv = "file:///p$id.jpg", createdAt = t, lat = 12.9, lng = 77.5)

    @Test fun gathersLastMonth() {
        val cards = listOf(
            card("Lunch at Jollygunj", at(30, 13)), card("Desserts at Jollygunj", at(30, 14), "loved it"),
            card("Coffee at Beanlore", at(2, 10, 12)),   // December: not in November
        )
        val pays = listOf(
            ExpenseEntity(merchant = "Jollygunj", amount = 1840.0, category = "Food", timestamp = at(30, 15)),
            ExpenseEntity(merchant = "BESCOM", amount = 960.0, category = "Bills", timestamp = at(5, 9)),
            ExpenseEntity(merchant = "Self", amount = 50000.0, category = "Other", timestamp = at(6, 9), type = "TRANSFER"),
        )
        val intents = listOf(IntentEntity(id = 1, dedupeKey = "a", kind = "watch", subject = "Dune", status = "done", updatedAt = at(20, 20)))
        val f = MonthlyRecap.facts(YearMonth.of(2026, 11), cards, pays, intents, z)
        assertEquals(2, f.saved)
        assertEquals(listOf("Jollygunj"), f.outings)
        assertEquals(listOf("Jollygunj"), f.loved)
        assertEquals(2800L, f.spent)
        assertEquals("Food" to 1840L, f.topCategories.first())
        assertEquals(listOf("Dune"), f.done)
        assertEquals("November", f.name)
        val t = MonthlyRecap.text(f, "A sweet month.", listOf("Jollygunj desserts"))
        assertTrue(t.contains("Spent: ₹2,800 (Food ₹1,840, Bills ₹960)") && t.contains("Ticked off: Dune"))
    }
}
