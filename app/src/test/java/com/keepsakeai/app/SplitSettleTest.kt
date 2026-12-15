package com.keepsakeai.app

import com.keepsakeai.app.agent.OutingJournal
import com.keepsakeai.app.agent.SplitSettle
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitSettleTest {
    private fun card(id: Long, tags: String) = MemoryEntity(id = id, title = "Lunch at Jollygunj", aiSummary = "lunch", rawContent = "",
        collectionName = "Journal", source = CaptureSource.CAMERA_SCAN, tagsCsv = tags, photoUrisCsv = "file:///a$id.jpg", lat = 12.9, lng = 77.5)
    private fun outing(tags: String) = OutingJournal.Outing(listOf(card(7, tags), card(8, "")), 0L, 1L, "Jollygunj")
    private val paid = ExpenseEntity(merchant = "JOLLYGUNJ FOODS", amount = 1840.0, category = "Food")

    @Test fun sharesIncludeYou() {
        assertEquals(613L, SplitSettle.share(1840.0, 2))
        assertEquals(920L, SplitSettle.share(1840.0, 1))
    }

    @Test fun offersOnlyWithPeopleAndAPayment() {
        val a = SplitSettle.offer(outing("with Asha,with Ravi"), paid)!!
        assertTrue(a.title.contains("₹1,840 at Jollygunj: ₹613 each from Asha, Ravi"))
        assertEquals("split_bill", a.tool)
        assertEquals(613L, JSONObject(a.args).getLong("each"))
        assertEquals("split:7", a.key)
        assertNull(SplitSettle.offer(outing(""), paid))
        assertNull(SplitSettle.offer(outing("with Asha"), null))
        assertNull(SplitSettle.offer(outing("with Asha"), paid.copy(amount = 120.0)))
    }
}
