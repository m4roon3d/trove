package com.keepsakeai.app

import com.keepsakeai.app.ai.PlaceMarkers
import com.keepsakeai.app.travel.StayLinks
import com.keepsakeai.app.ui.components.simpleMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StayLinksTest {
    @Test
    fun stayBecomesNameWithDatedBookingLinks() {
        val e = StayLinks.expand("- [[stay: Grand Palace Hotel, Yercaud | 2026-12-15 | 2]] near the lake, ~₹4,000/night")
        assertTrue(e.text.startsWith("- **Grand Palace Hotel** · [Booking.com](https://www.booking.com/searchresults.html?ss=Grand%20Palace%20Hotel%2C%20Yercaud&group_adults=2&no_rooms=1&checkin=2026-12-15&checkout=2026-12-17)"))
        assertTrue(e.text.contains("[Agoda](https://www.agoda.com/search?textToSearch=Grand%20Palace%20Hotel%2C%20Yercaud&adults=2&rooms=1&checkIn=2026-12-15&los=2)"))
        assertTrue(e.text.endsWith("near the lake, ~₹4,000/night"))
        assertEquals("Grand Palace Hotel", e.stays.single().name)
    }

    @Test
    fun missingDatesLeaveDatesOff() {
        val e = StayLinks.expand("[[stay: Some Resort, Yercaud]]")
        assertTrue(e.text.contains("ss=Some%20Resort%2C%20Yercaud&group_adults=2&no_rooms=1)"))
    }

    @Test
    fun browseAllLineHasEverySite() {
        val e = StayLinks.expand("[[stays: Yercaud | 2026-12-15 | 3]]")
        assertTrue(e.text.contains("checkout=2026-12-18"))
        assertTrue(e.text.contains("[MakeMyTrip](https://www.makemytrip.com/hotels/yercaud-hotels.html)"))
        assertTrue(e.text.contains("[Google Hotels](https://www.google.com/travel/search?q=hotels%20in%20Yercaud)"))
    }

    @Test
    fun placeMarkersExpandStaysAndAddMapsChips() {
        val p = PlaceMarkers.parse("Stay at [[stay: Lake View Inn, Yercaud]]; walk to [[place: Yercaud Lake, Yercaud, Tamil Nadu]].")
        assertEquals(listOf("Lake View Inn", "Yercaud Lake"), p.places.map { it.name })
        assertTrue(p.text.contains("**Lake View Inn** · [Booking.com]("))
    }

    @Test
    fun promptRuleCarriesToday() {
        assertTrue(StayLinks.promptRule(LocalDate.of(2026, 11, 29)).contains("today is 2026-11-29"))
    }

    @Test
    fun stayLineRendersAsTappableSiteNames() {
        val md = PlaceMarkers.parse("[[stay: Lake View Inn, Yercaud | 2026-12-15 | 2]] ~₹3,000").text
        assertEquals("Lake View Inn · Booking.com · Agoda · Google ~₹3,000", simpleMarkdown(md).text)
    }
}
