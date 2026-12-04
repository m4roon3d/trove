package com.keepsakeai.app

import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.intents.engine.IntentKinds
import com.keepsakeai.app.intents.engine.IntentMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class IntentEngineTest {
    @Test fun registryHasEveryKindOnce() {
        val ids = IntentKinds.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        listOf("watch", "read", "listen", "try_place", "trip", "place_task", "event", "buy", "gift", "return_item", "owe",
            "pay_bill", "cancel", "renew", "book", "follow_up", "todo", "call", "meet", "learn", "cook").forEach { assertNotNull(it, IntentKinds.of(it)) }
    }

    @Test fun promptAsksForTheNewKindsOnly() {
        val p = IntentKinds.promptLines()
        assertTrue(p.contains("\"type\": \"pay_bill\""))
        assertTrue(p.contains("\"type\": \"renew\""))
        assertFalse(p.contains("\"type\": \"watch\"")) // already in the capture prompt
    }

    @Test fun keysIgnoreCaseAndPunctuation() =
        assertEquals(IntentMatch.key("try_place", 4, "Toit, Indiranagar!"), IntentMatch.key("try_place", 4, "toit indiranagar"))

    @Test fun paymentsMatchTheirPlace() {
        assertTrue(IntentMatch.paymentMatches("Toit", "TOIT BREWPUB"))
        assertTrue(IntentMatch.paymentMatches("BESCOM electricity bill", "BESCOM"))
        assertTrue(IntentMatch.paymentMatches("Third Wave Coffee", "Third Wave Coffee Roasters Pvt Ltd"))
        assertFalse(IntentMatch.paymentMatches("Toit", "Swiggy"))
        assertFalse(IntentMatch.paymentMatches("Indian Tiffin Company", "ICICI Bank payment")) // "company", "bank" say nothing
    }

    @Test fun emailsNeedACueAndTheSubject() {
        assertTrue(IntentMatch.emailMatches("book", "dentist appointment", "Your appointment with Dr Rao Dental is confirmed for 12 Dec. Dentist: Dr Rao"))
        assertFalse(IntentMatch.emailMatches("book", "dentist appointment", "Your dentist newsletter for December"))
        assertTrue(IntentMatch.emailMatches("cancel", "Netflix", "Your Netflix membership has been cancelled"))
        assertTrue(IntentMatch.emailMatches("return_item", "Boat headphones Amazon", "Refund of ₹1,999 for boAt headphones from Amazon has been processed"))
        assertFalse(IntentMatch.emailMatches("watch", "Dune", "Dune tickets booked"))
    }

    @Test fun dueDates() {
        val z = ZoneId.of("Asia/Kolkata")
        assertEquals(LocalDate.of(2026, 12, 15).atTime(9, 0).atZone(z).toInstant().toEpochMilli(), IntentMatch.parseDue("2026-12-15", z))
        assertEquals(LocalDate.of(2026, 12, 15).atTime(19, 30).atZone(z).toInstant().toEpochMilli(), IntentMatch.parseDue("2026-12-15T19:30", z))
        assertNull(IntentMatch.parseDue("next week", z))
    }

    @Test fun chipsReadNaturally() {
        val z = ZoneId.of("Asia/Kolkata")
        val i = IntentEntity(dedupeKey = "k", kind = "watch", subject = "Dune 3", person = "Arun",
            dueAt = LocalDate.of(2026, 12, 18).atTime(9, 0).atZone(z).toInstant().toEpochMilli())
        assertEquals("watch · with Arun · by 18 Dec", IntentMatch.chip(i, z))
        assertEquals("watched · with Arun", IntentMatch.chip(i.copy(status = IntentMatch.DONE), z))
        assertEquals("gift · for Priya", IntentMatch.chip(IntentEntity(dedupeKey = "g", kind = "gift", subject = "scarf", person = "Priya"), z))
    }

    @Test fun snoozedComesBackWhenItsTime() {
        val i = IntentEntity(dedupeKey = "k", kind = "learn", subject = "guitar", status = IntentMatch.SNOOZED, snoozeUntil = 1000)
        assertFalse(IntentMatch.isOpen(i, now = 500))
        assertTrue(IntentMatch.isOpen(i, now = 1500))
    }
}
