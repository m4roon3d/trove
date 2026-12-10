package com.keepsakeai.app

import com.keepsakeai.app.agent.AgentId
import com.keepsakeai.app.agent.Watchers
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.preferences.Todo
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WatchersTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 10, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
    private val now = at(2026, 12, 10, 19)
    private fun spend(merchant: String, amount: Double, t: Long) = ExpenseEntity(merchant = merchant, amount = amount, category = "Bills", timestamp = t)
    private fun card(id: Long, title: String, raw: String, t: Long = now - 86_400_000L, url: String? = null, summary: String = "") =
        MemoryEntity(id = id, title = title, rawContent = raw, aiSummary = summary, collectionName = "Receipts", source = CaptureSource.EMAIL, sourceUrl = url, createdAt = t)

    @Test fun priceRiseAndNewSubscription() {
        val list = listOf(
            spend("Apple", 1499.0, at(2026, 9, 10)), spend("Apple", 1499.0, at(2026, 10, 10)), spend("Apple", 1499.0, at(2026, 11, 10)),
            spend("Apple", 1999.0, at(2026, 12, 10)),
            spend("Claude", 1999.0, at(2026, 12, 9)),
            spend("Swiggy", 300.0, at(2026, 12, 1)),
        )
        val found = Watchers.money(list, now, zone)
        val rise = found.first { it.key.startsWith("money:rise:apple") }
        assertEquals("Apple went up from ₹1,499 to ₹1,999", rise.title)
        assertEquals("add_todo", rise.tool)
        val sub = found.first { it.key == "money:new:claude" }
        assertEquals("New subscription? Claude ₹1,999", sub.title)
        assertEquals(AgentId.MONEY, sub.agent)
        assertTrue(found.none { it.key.contains("swiggy") })
    }

    @Test fun doubleCharge() {
        val list = listOf(spend("Zomato", 486.0, at(2026, 12, 10, 13, 0)), spend("Zomato", 486.0, at(2026, 12, 10, 13, 40)))
        val d = Watchers.money(list, now, zone).single { it.key.startsWith("money:double") }
        assertEquals("Charged twice? Zomato ₹486", d.title)
    }

    @Test fun refundsAndReturnWindows() {
        val found = Watchers.receipts(
            listOf(
                card(1, "Amazon order cancelled", "Your refund of Rs. 2,349 has been initiated and will reach your account in 5-7 days.", at(2026, 12, 8)),
                card(2, "Myntra order delivered", "Delivered today. Return window closes on 20 Dec 2026 for this item.", at(2026, 12, 9)),
                card(3, "Old refund", "Refund of ₹500 has been credited to your card", at(2026, 12, 9)),
            ), now, zone
        )
        val refund = found.single { it.key == "money:refund:1" }
        assertEquals("2026-12-15 10:00", JSONObject(refund.args).getString("when"))
        val ret = found.single { it.key == "money:return:2" }
        assertEquals("2026-12-18 10:00", JSONObject(ret.args).getString("when"))
        assertEquals(2, found.size)
    }

    @Test fun datesInManyShapes() {
        val today = LocalDate.of(2026, 12, 10)
        assertEquals(LocalDate.of(2026, 12, 20), Watchers.parseDate("20th December", today))
        assertEquals(LocalDate.of(2027, 1, 5), Watchers.parseDate("Jan 5", today))
        assertEquals(LocalDate.of(2026, 12, 24), Watchers.parseDate("24/12/2026 11:59 PM", today))
        assertEquals(LocalDate.of(2026, 12, 31), Watchers.parseDate("2026-12-31", today))
    }

    @Test fun tidyFindings() {
        val found = Watchers.tidy(
            listOf(
                card(5, "https://maps.app.goo.gl/xyz", "", url = "https://maps.app.goo.gl/xyz", summary = "Misty Hills homestay in Yercaud with a valley view. Good for families."),
                card(6, "Misty Hills", "", url = "https://maps.app.goo.gl/xyz?g=1"),
            ),
            listOf(Todo(9, "Renew passport photos", due = at(2026, 11, 1)), Todo(10, "Fresh one", due = at(2026, 12, 9))),
            now, zone
        )
        assertTrue(found.any { it.key == "tidy:stale:9" && it.tool == "close_todo" })
        assertTrue(found.none { it.key == "tidy:stale:10" })
        val rename = found.single { it.key == "tidy:title:5" }
        assertEquals("Misty Hills homestay in Yercaud with a valley", JSONObject(rename.args).getString("title"))
        assertTrue(found.any { it.key == "tidy:dupe:5-6" })
    }
}
