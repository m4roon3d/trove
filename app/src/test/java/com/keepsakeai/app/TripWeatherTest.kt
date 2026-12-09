package com.keepsakeai.app

import com.keepsakeai.app.weather.Day
import com.keepsakeai.app.weather.TripWeather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TripWeatherTest {
    private val sat = LocalDate.of(2026, 12, 19)
    private fun d(date: LocalDate, max: Double, min: Double, chance: Int, mm: Double = 0.0, uv: Double = 5.0) =
        Day(date, if (chance >= 50) 61 else 2, max, min, chance, mm, uv, null, null, 15.0)

    @Test fun kodaikanalInDecember() {
        val days = listOf(d(sat, 19.0, 9.0, 20), d(sat.plusDays(1), 17.0, 8.4, 70, 6.0), d(sat.plusDays(2), 18.0, 10.0, 30))
        val pack = TripWeather.packing(days)
        assertTrue(pack[0], pack[0].startsWith("A jacket or fleece for cold evenings (down to 8°)"))
        assertTrue(pack[1], pack[1].startsWith("An umbrella or rain jacket: rain likely on Sun"))
        assertEquals("Kodaikanal, Sat 19 Dec – Mon 21 Dec: 8° to 19°, rain likely on Sun.", TripWeather.headline("Kodaikanal", days))
    }

    @Test fun hotBeach() {
        val pack = TripWeather.packing(listOf(d(sat, 34.0, 26.0, 10, uv = 10.0)))
        assertEquals(2, pack.size)
        assertTrue(pack.any { it.startsWith("Light, breathable clothes") })
        assertTrue(pack.any { it.startsWith("Sunscreen") })
    }
}
