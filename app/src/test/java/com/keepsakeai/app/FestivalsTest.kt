package com.keepsakeai.app

import com.keepsakeai.app.delight.Festivals
import com.keepsakeai.app.delight.Festivals.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FestivalsTest {
    private fun on(y: Int, m: Int, d: Int) = Festivals.today(LocalDate.of(y, m, d))?.kind

    @Test fun festivalsOnTheirDays() {
        assertEquals(Kind.CHRISTMAS, on(2026, 12, 24))
        assertEquals(Kind.NEW_YEAR, on(2026, 12, 31))
        assertEquals(Kind.NEW_YEAR, on(2027, 1, 1))
        assertEquals(Kind.SANKRANTI, on(2027, 1, 15))
        assertEquals(Kind.HOLI, on(2027, 3, 22))
        assertEquals(Kind.GANESHA, on(2027, 9, 4))
        assertEquals(Kind.DIWALI, on(2027, 10, 29))
        assertEquals(Kind.MONSOON, on(2027, 7, 20))
    }

    @Test fun ordinaryDaysHaveNothing() {
        assertNull(on(2026, 12, 4))
        assertNull(on(2027, 2, 10))
        assertNull(on(2027, 12, 19))
    }

    @Test fun nextFestivalFromToday() {
        val n = Festivals.next(LocalDate.of(2026, 12, 4))!!
        assertEquals(Kind.CHRISTMAS, n.kind)
        assertEquals(LocalDate.of(2026, 12, 20), n.from)
    }
}
