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

class MoreIntentKindsTest {
    private val z = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(9, 0).atZone(z).toInstant().toEpochMilli()

    @Test fun everyNewKindIsRegistered() {
        listOf("habit", "course", "goal", "invest", "fd", "claim", "collect", "tax", "budget", "sub_review", "service", "appointment",
            "refill", "care", "expiry", "warranty", "document", "birthday", "thank", "reply", "visit", "lend", "borrow", "photograph", "festival")
            .forEach { assertNotNull(it, IntentKinds.of(it)) }
        assertEquals(46, IntentKinds.all.size)
        assertTrue(IntentKinds.isOngoing("habit") && IntentKinds.isOngoing("goal") && IntentKinds.isOngoing("budget"))
        assertFalse(IntentKinds.isOngoing("watch"))
    }

    @Test fun repeatsKeepTheCalendarDay() {
        assertEquals(at(2027, 3, 12), IntentMatch.nextDue(at(2026, 3, 12), 365, z))
        assertEquals(at(2027, 1, 31), IntentMatch.nextDue(at(2026, 12, 31), 30, z))
        assertEquals(at(2027, 6, 2), IntentMatch.nextDue(at(2026, 12, 4), 180, z))
        val i = IntentEntity(dedupeKey = "birthday|3|amma", kind = "birthday", subject = "birthday", person = "Amma")
        assertEquals("birthday|3|amma#2027-03-12", IntentMatch.repeatKey(i, at(2027, 3, 12), z))
        assertEquals("birthday|3|amma#2028-03-12", IntentMatch.repeatKey(i.copy(dedupeKey = "birthday|3|amma#2027-03-12"), at(2028, 3, 12), z))
        assertEquals(365, IntentMatch.every(i))
        assertEquals(30, IntentMatch.every(IntentEntity(dedupeKey = "k", kind = "invest", subject = "SIP", paramsJson = "{\"every\":30}")))
        assertNull(IntentMatch.every(IntentEntity(dedupeKey = "k", kind = "invest", subject = "PPF")))
    }

    @Test fun creditsMatchTheAmountWaitedFor() {
        assertTrue(IntentMatch.creditMatches(25000.0, 25000.0))
        assertTrue(IntentMatch.creditMatches(1999.0, 1999.5))
        assertTrue(IntentMatch.creditMatches(50000.0, 49500.0)) // 1% off, e.g. a deduction
        assertFalse(IntentMatch.creditMatches(25000.0, 2500.0))
        assertFalse(IntentMatch.creditMatches(null, 500.0))
    }

    @Test fun subscriptionsAreSteadySmallMonthlyPayments() {
        val now = at(2026, 12, 4)
        val pays = listOf(
            IntentMatch.Payment("NETFLIX.COM", 649.0, at(2026, 9, 5)), IntentMatch.Payment("NETFLIX.COM", 649.0, at(2026, 10, 5)),
            IntentMatch.Payment("NETFLIX.COM", 649.0, at(2026, 11, 5)),
            IntentMatch.Payment("Swiggy", 420.0, at(2026, 9, 3)), IntentMatch.Payment("Swiggy", 180.0, at(2026, 10, 9)),
            IntentMatch.Payment("Swiggy", 760.0, at(2026, 11, 20)), // varies: not a subscription
            IntentMatch.Payment("Spotify", 119.0, at(2026, 11, 1)), IntentMatch.Payment("Spotify", 119.0, at(2026, 11, 28)), // two months only
            IntentMatch.Payment("Landlord", 25000.0, at(2026, 9, 1)), IntentMatch.Payment("Landlord", 25000.0, at(2026, 10, 1)),
            IntentMatch.Payment("Landlord", 25000.0, at(2026, 11, 1)), // too big to be a subscription
        )
        assertEquals(mapOf("NETFLIX.COM" to 649.0), IntentMatch.subscriptions(pays, now, z))
    }

    @Test fun progressReads() {
        assertEquals("2 of 3 this week", IntentMatch.progressText("habit", 2.0, 3.0))
        assertEquals("₹40,000 of ₹2,00,000", IntentMatch.progressText("goal", 40000.0, 200000.0))
        assertEquals("₹5,200 of ₹8,000 this month", IntentMatch.progressText("budget", 5200.0, 8000.0))
        assertNull(IntentMatch.progressText("watch", 1.0, null))
        val h = IntentMatch.withParam(IntentEntity(dedupeKey = "h", kind = "habit", subject = "run"), "progress", "2 of 3 this week")
        assertEquals("habit · 2 of 3 this week", IntentMatch.chip(h, z))
    }

    @Test fun chipsForPeople() {
        assertEquals("birthday · Amma's", IntentMatch.chip(IntentEntity(dedupeKey = "b", kind = "birthday", subject = "birthday", person = "Amma"), z))
        assertEquals("borrowed · from Arun", IntentMatch.chip(IntentEntity(dedupeKey = "b", kind = "borrow", subject = "tripod", person = "Arun"), z))
    }

    @Test fun emailsForTheNewKinds() {
        assertTrue(IntentMatch.emailMatches("course", "Coursera Data Engineering", "Congratulations! You completed Data Engineering on Coursera"))
        assertTrue(IntentMatch.emailMatches("tax", "file ITR", "ITR-1 acknowledgement for AY 2027-28: your ITR has been e-verified"))
        assertTrue(IntentMatch.emailMatches("claim", "health insurance claim Star Health", "Your Star Health claim has been approved and settled"))
        assertFalse(IntentMatch.emailMatches("claim", "health insurance claim Star Health", "Star Health: renew your policy today"))
    }

    @Test fun festivalsByName() {
        val d = LocalDate.of(2026, 12, 4)
        assertEquals(LocalDate.of(2027, 1, 13), com.keepsakeai.app.delight.Festivals.nextNamed("Pongal at home", d)?.from)
        assertEquals(LocalDate.of(2027, 10, 26), com.keepsakeai.app.delight.Festivals.nextNamed("Diwali shopping", d)?.from)
        assertEquals(LocalDate.of(2026, 12, 20), com.keepsakeai.app.delight.Festivals.nextNamed("Christmas tree", d)?.from)
        assertNull(com.keepsakeai.app.delight.Festivals.nextNamed("weekend plans", d))
    }

    @Test fun paymentsTickOffPayTodos() {
        val dec6 = at(2026, 12, 6); val dec5 = at(2026, 12, 5); val nov6 = at(2026, 11, 6)
        assertTrue(IntentMatch.settlesByPayment("Pay Airtel mobile bill", dec6, "Bharti Airtel Limited", dec5))
        assertTrue(IntentMatch.settlesByPayment("Recharge Airtel", null, "AIRTEL PAYMENTS BANK", dec5))
        assertFalse(IntentMatch.settlesByPayment("Pay Airtel mobile bill", dec6, "Bharti Airtel Limited", nov6)) // last month's bill
        assertFalse(IntentMatch.settlesByPayment("Call Airtel about the router", dec6, "Bharti Airtel Limited", dec5)) // not a payment to-do
        assertFalse(IntentMatch.settlesByPayment("Pay BESCOM bill", dec6, "Bharti Airtel Limited", dec5))
    }
}
