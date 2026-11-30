package com.keepsakeai.app

import com.keepsakeai.app.ui.theme.SunClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class SunClockTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun near(expected: LocalTime, actual: LocalTime, minutes: Long = 8) =
        assertTrue("expected ~$expected, got $actual", Math.abs(Duration.between(expected, actual).toMinutes()) <= minutes)

    @Test fun bengaluruEndOfNovember() {
        // Published times for Bengaluru, 30 Nov: sunrise ~6:22, sunset ~17:53 IST.
        val (rise, set) = SunClock.times(LocalDate.of(2026, 11, 30), 12.97, 77.59, ist)!!
        near(LocalTime.of(6, 22), rise)
        near(LocalTime.of(17, 53), set)
    }

    @Test fun kolkataInJune() {
        // Kolkata, 21 Jun: sunrise ~4:52, sunset ~18:22 IST.
        val (rise, set) = SunClock.times(LocalDate.of(2026, 6, 21), 22.57, 88.36, ist)!!
        near(LocalTime.of(4, 52), rise)
        near(LocalTime.of(18, 22), set)
    }

    @Test fun nightIsSunsetToSunrise() {
        fun at(h: Int, m: Int) = ZonedDateTime.of(2026, 11, 30, h, m, 0, 0, ist)
        assertTrue(SunClock.isNight(at(19, 36), 12.97, 77.59))
        assertTrue(SunClock.isNight(at(5, 0), 12.97, 77.59))
        assertFalse(SunClock.isNight(at(12, 0), 12.97, 77.59))
        assertFalse(SunClock.isNight(at(17, 30), 12.97, 77.59))
    }

    @Test fun withoutALocationItUsesAnIndianEvening() {
        fun at(h: Int) = ZonedDateTime.of(2026, 11, 30, h, 0, 0, 0, ist)
        assertTrue(SunClock.isNight(at(19), null, null))
        assertFalse(SunClock.isNight(at(18), null, null))
        assertEquals(SunClock.FALLBACK_LIGHT_FROM to SunClock.FALLBACK_DARK_FROM, SunClock.window(at(12), null, null))
    }

    @Test fun midnightSunFallsBack() =
        assertEquals(null, SunClock.times(LocalDate.of(2026, 6, 21), 78.2, 15.6, ZoneId.of("Arctic/Longyearbyen")))
}
