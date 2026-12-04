package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.explore.Explorations
import com.keepsakeai.app.intents.IntentActions
import com.keepsakeai.app.travel.Trips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TripsTest {
    private val plan = """
        **Don't miss**:
        - **Yercaud Lake** [Google Maps](https://www.google.com/maps/search/?api=1&query=Yercaud+Lake%2C+Yercaud)
        **Where to stay**: **Hotel** · [Booking.com](https://www.booking.com/searchresults.html?ss=Hotel%2C%20Yercaud&group_adults=2&no_rooms=1&checkin=2026-12-15&checkout=2026-12-16)
    """.trimIndent()
    private val card = MemoryEntity(
        id = 7, title = "Yercaud trip", aiSummary = "", collectionName = "Travel", source = CaptureSource.TEXT_NOTE, tagsCsv = "trip",
        rawContent = Explorations.setLookup("Plan Yercaud", "29 Nov 2026", IntentActions.TRIP_PLAN, "Yercaud", plan)
    )

    @Test fun datesComeFromTheStayLink() {
        val t = Trips.of(card)!!
        assertEquals("Yercaud", t.destination)
        assertEquals(LocalDate.of(2026, 12, 15), t.start)
        assertEquals(LocalDate.of(2026, 12, 16), t.end)
        assertEquals(2, t.days)
    }

    @Test fun flightDateWhenThereIsNoStay() =
        assertEquals(LocalDate.of(2026, 12, 15) to LocalDate.of(2026, 12, 16),
            Trips.datesFromPlan("[Google Flights](https://www.google.com/travel/flights?q=Flights%20from%20Bengaluru%20to%20Salem%20on%202026-12-15)"))

    @Test fun countdownAndDays() {
        val t = Trips.of(card)!!
        assertEquals(Trips.Status.Ahead(11), Trips.status(t, LocalDate.of(2026, 12, 4)))
        assertEquals(Trips.Status.OnTrip(1, 2), Trips.status(t, LocalDate.of(2026, 12, 15)))
        assertEquals(Trips.Status.OnTrip(2, 2), Trips.status(t, LocalDate.of(2026, 12, 16)))
        assertEquals(Trips.Status.Done, Trips.status(t, LocalDate.of(2026, 12, 17)))
        assertEquals(Trips.Status.NoDates, Trips.status(t.copy(start = null), LocalDate.of(2026, 12, 4)))
    }

    @Test fun placesSplitAcrossDays() {
        val s = listOf("Lake", "Lady's Seat", "Pagoda Point", "Killiyur Falls", "Bear's Cave")
        assertEquals(listOf("Lake", "Lady's Seat", "Pagoda Point"), Trips.forDay(s, 1, 2))
        assertEquals(listOf("Killiyur Falls", "Bear's Cave"), Trips.forDay(s, 2, 2))
        assertTrue(Trips.forDay(s, 3, 2).isEmpty())
    }

    @Test fun spendsAreTheTripDaysOnly() {
        val z = ZoneId.of("Asia/Kolkata")
        fun at(d: Int, h: Int) = LocalDate.of(2026, 12, d).atTime(h, 0).atZone(z).toInstant().toEpochMilli()
        fun e(id: Long, ts: Long, type: String = TxnType.EXPENSE) = ExpenseEntity(id = id, merchant = "x", amount = 100.0, category = "Food", timestamp = ts, type = type)
        val all = listOf(e(1, at(14, 22)), e(2, at(15, 9)), e(3, at(16, 23)), e(4, at(17, 1)), e(5, at(15, 10), TxnType.TRANSFER))
        assertEquals(listOf(2L, 3L), Trips.spends(all, Trips.of(card)!!, z).map { it.id })
    }

    @Test fun bookingsMentionTheDestination() {
        fun m(id: Long, t: String) = MemoryEntity(id = id, title = t, rawContent = "", aiSummary = "", collectionName = "Travel", source = CaptureSource.EMAIL)
        assertEquals(listOf(2L), Trips.bookings(listOf(card, m(2, "Hotel booking in Yercaud"), m(3, "Goa flight")), Trips.of(card)!!).map { it.id })
    }

    @Test fun packingLinesAreCleaned() =
        assertEquals(listOf("Warm jacket", "Umbrella", "Walking shoes"), Trips.lines("Here you go:\n- **Warm jacket**\n* Umbrella\n• Walking shoes\n"))

    @Test fun noPlanNoTrip() = assertNull(Trips.of(card.copy(rawContent = "just a note")))
}
