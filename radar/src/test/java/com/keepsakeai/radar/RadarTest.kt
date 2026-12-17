package com.keepsakeai.radar

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RadarTest {
    private val now = Radar.at9(LocalDate.of(2026, 12, 17))
    private fun item(end: LocalDate?) = Item(1, "Samsung TV", Group.HOME, endsMillis = end?.let { Radar.at9(it) } ?: 0L)

    @Test fun statusBuckets() {
        assertEquals(Status.ENDED, Radar.status(item(LocalDate.of(2026, 12, 1)), now))
        assertEquals(Status.SOON, Radar.status(item(LocalDate.of(2027, 1, 10)), now))
        assertEquals(Status.LATER, Radar.status(item(LocalDate.of(2027, 6, 1)), now))
        assertEquals(Status.NO_DATE, Radar.status(item(null), now))
    }

    @Test fun daysLeftCountsCalendarDays() = assertEquals(1, Radar.daysLeft(item(LocalDate.of(2026, 12, 18)), now))

    @Test fun oneYearWarrantyEndsTheDayBefore() =
        assertEquals(Radar.at9(LocalDate.of(2027, 3, 11)), Radar.endFrom(Radar.at9(LocalDate.of(2026, 3, 12)), 12))

    @Test fun troveTitlesUseWordsTroveKnows() {
        assertEquals("Samsung TV warranty ends", Radar.troveTitle(item(null)))
        assertEquals("Car insurance expires", Radar.troveTitle(Item(2, "Car insurance", Group.INSURANCE, kind = "renewal")))
    }

    @Test fun guessesGroups() {
        assertEquals(Group.INSURANCE, Radar.guessGroup("Car insurance ends"))
        assertEquals(Group.VEHICLE, Radar.guessGroup("Bike PUC"))
        assertEquals(Group.IDS, Radar.guessGroup("Passport expires"))
        assertEquals(Group.HOME, Radar.guessGroup("LG washing machine warranty ends"))
    }

    @Test fun namesFromTroveTitles() {
        assertEquals("Samsung TV", Radar.nameFromTroveTitle("Samsung TV warranty ends"))
        assertEquals("Passport", Radar.nameFromTroveTitle("Passport expires on 3 Mar"))
    }

    @Test fun findsTroveExpiriesNotYetAdded() =
        assertEquals(listOf("b"), Radar.notYetIn(listOf(item(null).copy(troveId = 5L)), listOf(5L to "a", 6L to "b")))
}
