package com.keepsakeai.app

import com.keepsakeai.app.agent.LookOut
import com.keepsakeai.app.data.local.IntentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LookOutTest {
    private val today = LocalDate.of(2026, 12, 12)
    private fun intent(kind: String, subject: String, id: Long = 1, amount: Double? = null) =
        IntentEntity(id = id, dedupeKey = "$kind|$id|$subject", kind = kind, subject = subject, memoryId = id, amount = amount)

    private val answer = """Here you go:
        ```json
        {"watch":[{"title":"Dune: Part Three","status":"dated","date":"2026-12-18","where":"theatres"},
                  {"title":"The Bear season 5","status":"streaming","date":null,"where":"JioHotstar"},
                  {"title":"Unknown film","status":"unknown","date":null,"where":null}],
         "buy":[{"item":"Sony WH-1000XM6","low_price":26990,"store":"Croma","url":"https://www.croma.com/x"},
                {"item":"Kindle Paperwhite","low_price":null,"store":null,"url":null}],
         "subs":[{"name":"Netflix","price":649,"period":"month"},{"name":"Spotify","price":119,"period":"month"}]}
        ```"""

    @Test fun parsesFencedJson() {
        val r = LookOut.parse(answer)!!
        assertEquals(3, r.watch.size)
        assertEquals(LocalDate.of(2026, 12, 18), r.watch[0].date)
        assertNull(r.buy[1].low)
        assertEquals(649.0, r.subs[0].price!!, 0.01)
    }

    @Test fun garbageIsNull() = assertNull(LookOut.parse("no json here"))

    @Test fun thresholds() {
        assertTrue(LookOut.dropped(30000.0, 26990.0))
        assertFalse(LookOut.dropped(27500.0, 26990.0))
        assertFalse(LookOut.dropped(null, 26990.0))
        assertTrue(LookOut.above(499.0, 649.0))
        assertFalse(LookOut.above(649.0, 649.0))
    }

    @Test fun findingsCoverReleasesDropsAndPriceRises() {
        val watch = listOf(intent("watch", "Dune Part Three", 1), intent("watch", "The Bear", 2))
        val buy = listOf(intent("buy", "Sony WH-1000XM6 headphones", 3))
        val subs = listOf("Netflix" to 499.0, "Spotify" to 119.0)
        val last = mutableMapOf("sony wh 1000xm6 headphones" to 29990.0)
        val (found, dated) = LookOut.findings(LookOut.parse(answer)!!, watch, buy, subs, last, today)
        val titles = found.map { it.title }
        assertTrue(titles.any { it.startsWith("📅 Dune Part Three: out 18 Dec") })
        assertTrue(titles.any { it == "🍿 The Bear is now on JioHotstar" })
        assertTrue(titles.any { it.startsWith("📉 Sony WH-1000XM6 headphones: ₹26,990 at Croma (was ₹29,990)") })
        assertTrue(titles.any { it.startsWith("💳 Netflix now ₹649/month") })
        assertFalse(titles.any { it.contains("Spotify") })
        assertEquals("open_link", found.first { it.title.startsWith("📉") }.tool)
        assertEquals(1, dated.size)
        assertEquals(26990.0, last["sony wh 1000xm6 headphones"]!!, 0.01)
    }

    @Test fun firstPriceIsJustABaseline() {
        val last = mutableMapOf<String, Double>()
        val (found, _) = LookOut.findings(LookOut.parse(answer)!!, emptyList(), listOf(intent("buy", "Sony WH-1000XM6", 3)), emptyList(), last, today)
        assertTrue(found.isEmpty())
        assertEquals(1, last.size)
    }
}
