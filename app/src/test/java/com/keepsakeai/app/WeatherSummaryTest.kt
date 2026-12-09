package com.keepsakeai.app

import com.keepsakeai.app.weather.Air
import com.keepsakeai.app.weather.Day
import com.keepsakeai.app.weather.Hour
import com.keepsakeai.app.weather.Now
import com.keepsakeai.app.weather.Weather
import com.keepsakeai.app.weather.WeatherSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class WeatherSummaryTest {
    private val seven = LocalDateTime.of(2026, 12, 9, 7, 0)

    /** Hours 7 am to 6 am tomorrow; [at] tweaks single hours. */
    private fun weather(
        max: Double = 28.4, min: Double = 17.2, uv: Double = 6.0, air: Air? = null,
        at: (Int) -> Hour? = { null }, code: (Int) -> Int = { 0 },
    ): Weather {
        val hours = (0 until 24).map { i ->
            val t = seven.plusHours(i.toLong())
            at(t.hour) ?: Hour(t, 18.0 + if (t.hour in 7..15) (t.hour - 7) else 8 - (t.hour - 15).coerceAtLeast(0), 5, code(t.hour), true)
        }
        return Weather("Jayanagar, Bengaluru", 0L, Now(18.0, 18.0, 70, 8.0, 90, 0, true, 0.0), hours,
            listOf(Day(seven.toLocalDate(), 0, max, min, 10, 0.0, uv, null, null, 12.0)), air, "ecmwf_ifs")
    }

    @Test fun sunnyDay() {
        val n = WeatherSummary.compose(weather(), seven)!!
        assertEquals("☀️ A sunny day · 17° to 28°", n.title)
        assertTrue(n.text, n.text.startsWith("Clear skies all day. Around 17° early on, warming to 28° by 3 pm. No rain expected."))
    }

    @Test fun rainLaterIsTheHeadline() {
        val w = weather(code = { h -> if (h in 15..19) 61 else 2 }, at = { h ->
            if (h in 15..19) Hour(seven.withHour(h), 24.0, 70, 61, true, rainMm = 1.5) else null
        })
        val n = WeatherSummary.compose(w, seven)!!
        assertEquals("🌦️ Rain likely this afternoon · 17° to 28°", n.title)
        assertTrue(n.text, "Rain looks likely from about 3 pm (70%), so keep an umbrella handy." in n.text)
        assertTrue(n.text, n.text.startsWith("Partly cloudy this morning, turning rainy"))
    }

    @Test fun hotStrongSunWindAndPoorAir() {
        val w = weather(max = 37.0, uv = 10.0, air = Air(165, "moderate", 70.0, 120.0), at = { h ->
            if (h == 14) Hour(seven.withHour(14), 37.0, 0, 0, true, gust = 48.0) else null
        })
        val n = WeatherSummary.compose(w, seven)!!
        assertEquals("☀️ Sunny and hot · 17° to 37°", n.title)
        assertTrue("breezy, with gusts up to 48 km/h" in n.text)
        assertTrue("UV 10" in n.text)
        assertTrue("AQI 165" in n.text)
    }

    @Test fun storms() {
        val w = weather(code = { h -> if (h in 16..18) 95 else 1 }, at = { h ->
            if (h == 16) Hour(seven.withHour(16), 25.0, 80, 95, true, rainMm = 6.0) else null
        })
        val n = WeatherSummary.compose(w, seven)!!
        assertEquals("⛈️ Thunderstorms likely this afternoon · 17° to 28°", n.title)
        assertTrue("Thunderstorms could roll in around 4 pm" in n.text)
    }

    @Test fun noForecastForTodayMeansNoNote() {
        assertNull(WeatherSummary.compose(weather(), seven.plusDays(2)))
    }
}
