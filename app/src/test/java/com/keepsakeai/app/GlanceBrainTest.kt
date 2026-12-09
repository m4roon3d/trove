package com.keepsakeai.app

import com.keepsakeai.app.capture.LiveOrders
import com.keepsakeai.app.widget.GlanceBrain
import com.keepsakeai.app.widget.GlanceBrain.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class GlanceBrainTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0, day: Int = 9) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()
    private val min = 60_000L

    @Test fun meetingSoonBeatsEverydayThings() {
        val now = at(10, 50)
        val cards = GlanceBrain.cards(
            GlanceBrain.Input(
                now = now, zone = zone,
                events = listOf(GlanceBrain.Event(1, "Team sync", at(11), at(11, 30), false, link = "https://meet.google.com/abc-defg-hij")),
                tasks = listOf(GlanceBrain.Task(2, "Call plumber", at(18))),
            )
        )
        val top = cards.first()
        assertEquals("Team sync", top.title)
        assertTrue(top.sub!!.startsWith("in 10 min"))
        assertEquals("join", top.act!!.label)
        assertTrue(cards.any { it.kind == Kind.TODO })
    }

    @Test fun officialWarningAlwaysFirstAndNotLearnedAway() {
        val cards = GlanceBrain.cards(
            GlanceBrain.Input(
                now = at(15), zone = zone,
                alerts = listOf(GlanceBrain.Alert("ndma1", "Heavy rain warning", "Orange alert for Bengaluru", severe = true, official = true)),
                live = listOf(LiveOrders.Update("in.swiggy.android", "Swiggy", false, LiveOrders.Stage.ARRIVING, 12, "Arriving in 12 mins", at(14, 58))),
                penalty = mapOf(Kind.ALERT to 30),
            )
        )
        assertEquals(Kind.ALERT, cards.first().kind)
        assertEquals(100, cards.first().score)
        assertEquals("Swiggy order · 10 min away", cards[1].title)
    }

    @Test fun billsGetMoreUrgentAsTheyNear() {
        fun scoreFor(daysAhead: Int) = GlanceBrain.cards(
            GlanceBrain.Input(now = at(9), zone = zone, dues = listOf(GlanceBrain.Due(5, "Pay credit card XX3092", at(9, day = 9 + daysAhead))))
        ).first { it.kind == Kind.MONEY }.score
        assertTrue(scoreFor(0) > scoreFor(2))
        assertTrue(scoreFor(2) > scoreFor(4))
        assertTrue(GlanceBrain.cards(GlanceBrain.Input(now = at(9), zone = zone, dues = listOf(GlanceBrain.Due(5, "x", at(9, day = 20))))).none { it.kind == Kind.MONEY })
    }

    @Test fun notNowHidesAndLowers() {
        val base = GlanceBrain.Input(now = at(12), zone = zone, tasks = listOf(GlanceBrain.Task(7, "Renew insurance", at(8, day = 7))))
        val plain = GlanceBrain.cards(base).first { it.kind == Kind.TODO }
        assertTrue(GlanceBrain.cards(base.copy(snoozed = setOf(plain.key))).none { it.key == plain.key })
        val lowered = GlanceBrain.cards(base.copy(penalty = mapOf(Kind.TODO to GlanceBrain.penaltyFor(2)))).first { it.kind == Kind.TODO }
        assertEquals(plain.score - 12, lowered.score)
        assertEquals(30, GlanceBrain.penaltyFor(10))
    }

    @Test fun momentsOfTheDay() {
        val morning = GlanceBrain.cards(
            GlanceBrain.Input(
                now = at(7, 30), zone = zone,
                events = listOf(GlanceBrain.Event(1, "Dentist", at(9, 30), at(10, 30), false)),
                sky = GlanceBrain.Sky(24.0, "Clear", null, null, true, rainAt = "4 pm"),
            )
        ).first { it.kind == Kind.MOMENT }
        assertTrue(morning.title.startsWith("Good morning · 1 thing"))
        assertTrue(morning.sub!!.contains("rain likely around 4 pm"))

        val night = GlanceBrain.cards(
            GlanceBrain.Input(now = at(21, 15), zone = zone, tomorrowFirst = GlanceBrain.Event(3, "Flight to Chennai", at(6, 40, day = 10), at(8, day = 10), false))
        ).first { it.kind == Kind.MOMENT }
        assertEquals("Tomorrow: Flight to Chennai", night.title)
        assertEquals("at 6:40 am", night.sub)
    }

    @Test fun goldenHourOnlyWhenClear() {
        val sunset = at(18, 0)
        val sky = GlanceBrain.Sky(26.0, "Clear", at(6, 30), sunset, true)
        val card = GlanceBrain.cards(GlanceBrain.Input(now = at(17, 10), zone = zone, sky = sky)).firstOrNull { it.kind == Kind.GOLDEN }
        assertNotNull(card)
        assertEquals("Golden light until 6 pm", card!!.title)
        assertNull(GlanceBrain.cards(GlanceBrain.Input(now = at(17, 10), zone = zone, sky = sky.copy(clearish = false))).firstOrNull { it.kind == Kind.GOLDEN })
        assertNull(GlanceBrain.cards(GlanceBrain.Input(now = at(15), zone = zone, sky = sky)).firstOrNull { it.kind == Kind.GOLDEN })
    }

    @Test fun tripsBirthdaysAndMemories() {
        val cards = GlanceBrain.cards(
            GlanceBrain.Input(
                now = at(10), zone = zone,
                trips = listOf(GlanceBrain.Trip(11, "Yercaud", 5, null, null, packed = 4, toPack = 12)),
                birthdays = listOf(GlanceBrain.Birthday("Asha", 0, null)),
                onThisDay = 1 to 8,
            )
        )
        assertEquals("Asha's birthday today", cards.first().title)
        assertTrue(cards.any { it.title == "Yercaud in 5 days" && it.sub == "4 of 12 packed" })
        assertTrue(cards.any { it.title == "A year ago today" })
    }

    @Test fun redrawsAtTheNextChange() {
        val now = at(10, 50)
        val i = GlanceBrain.Input(now = now, zone = zone, events = listOf(GlanceBrain.Event(1, "Team sync", at(11), at(11, 30), false)))
        // Within the quarter-hour before it starts: every minute.
        assertEquals(now + min, GlanceBrain.nextChange(i))
        val earlier = i.copy(now = at(9))
        assertEquals(at(10), GlanceBrain.nextChange(earlier))
    }
}
