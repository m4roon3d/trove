package com.keepsakeai.app

import com.keepsakeai.app.ai.PlaceMarkers
import com.keepsakeai.app.travel.TravelLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TravelLinksTest {
    @Test
    fun airGetsGoogleFlightsAndMakeMyTripWithDate() {
        val t = TravelLinks.expand("- [[go: air | Bengaluru | Salem | 2026-12-15 | BLR-SXV]] ~1h")
        assertTrue(t.startsWith("- **Fly Bengaluru → Salem** · [Google Flights](https://www.google.com/travel/flights?q=Flights%20from%20Bengaluru%20to%20Salem%20on%202026-12-15)"))
        assertTrue(t.contains("[MakeMyTrip](https://www.makemytrip.com/flight/search?itinerary=BLR-SXV-15/12/2026&tripType=O&paxType=A-1_C-0_I-0&intl=false&cabinClass=E)"))
        assertTrue(t.endsWith(" ~1h"))
    }

    @Test
    fun makeMyTripNeedsCodesAndDate() {
        assertNull(TravelLinks.makeMyTripFlights("Bengaluru-Salem", LocalDate.of(2026, 12, 15)))
        assertNull(TravelLinks.makeMyTripFlights("BLR-SXV", null))
        assertTrue(!TravelLinks.expand("[[go: air | Bengaluru | Salem]]").contains("MakeMyTrip"))
    }

    @Test
    fun trainAndRoad() {
        val t = TravelLinks.expand("[[go: train | Bengaluru | Salem | 2026-12-15]]")
        assertTrue(t.contains("[IRCTC](https://www.irctc.co.in/nget/train-search)"))
        assertTrue(t.contains("q=trains%20from%20Bengaluru%20to%20Salem"))
        val r = TravelLinks.expand("[[go: road | Bengaluru | Yercaud]]")
        assertTrue(r.contains("[Route](https://www.google.com/maps/dir/?api=1&origin=Bengaluru&destination=Yercaud&travelmode=driving)"))
        assertTrue(r.contains("[Buses on redBus](https://www.redbus.in/bus-tickets/bangalore-to-yercaud)"))
    }

    @Test
    fun placeMarkersExpandTravel() {
        val p = PlaceMarkers.parse("[[go: road | Bengaluru | Yercaud]] about 5h")
        assertTrue(p.text.startsWith("**Road Bengaluru → Yercaud** · [Route]("))
    }

    @Test
    fun brokenMarkerIsDropped() = assertEquals("x  y", TravelLinks.expand("x [[go: air]] y"))
}
