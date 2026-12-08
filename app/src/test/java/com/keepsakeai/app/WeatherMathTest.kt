package com.keepsakeai.app

import com.keepsakeai.app.weather.WeatherMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeatherMathTest {

    @Test fun indianAqiUsesTheWorsePollutant() {
        // PM2.5 45 is "satisfactory" (76); PM10 180 is "moderate" (154): AQI 154, moderate.
        val a = WeatherMath.indianAqi(45.0, 180.0)!!
        assertEquals(154, a.aqi)
        assertEquals("moderate", a.label)
        assertEquals("good", WeatherMath.indianAqi(12.0, 20.0)!!.label)
        assertEquals("severe", WeatherMath.indianAqi(400.0, null)!!.label)
        assertNull(WeatherMath.indianAqi(null, null))
    }

    @Test fun codesAndCompass() {
        assertEquals(WeatherMath.Sky.STORM, WeatherMath.sky(95))
        assertEquals("Light rain", WeatherMath.label(61))
        assertEquals("SW", WeatherMath.compass(225))
        assertEquals("N", WeatherMath.compass(350))
        assertEquals("high", WeatherMath.uvLabel(7.0))
    }

    @Test fun parsesOpenMeteo() {
        val hours = (0 until 48).map { i -> "2026-12-08T%02d:00".format(i % 24).let { if (i >= 24) it.replace("12-08", "12-09") else it } }
        val forecast = """
            {"current":{"time":"2026-12-08T06:15","temperature_2m":19.4,"apparent_temperature":19.0,"relative_humidity_2m":82,
              "wind_speed_10m":9.7,"wind_direction_10m":90,"weather_code":2,"is_day":1,"precipitation":0.0},
             "hourly":{"time":[${hours.joinToString(",") { "\"$it\"" }}],
               "temperature_2m":[${(0 until 48).joinToString(",") { (18 + it % 10).toString() }}],
               "precipitation_probability":[${(0 until 48).joinToString(",") { if (it == 10) "null" else "20" }}],
               "weather_code":[${(0 until 48).joinToString(",") { "2" }}],
               "is_day":[${(0 until 48).joinToString(",") { "1" }}]},
             "daily":{"time":["2026-12-07","2026-12-08","2026-12-09","2026-12-10","2026-12-11","2026-12-12","2026-12-13"],
               "weather_code":[3,2,61,63,1,0,0],"temperature_2m_max":[27,28,26,24,27,28,29],"temperature_2m_min":[17,18,18,17,16,16,17],
               "precipitation_probability_max":[10,20,70,85,15,null,5],"precipitation_sum":[0,0,4.2,12.5,0,0,0],
               "uv_index_max":[7,7.5,4,3,8,8,8],"sunrise":["2026-12-07T06:31","2026-12-08T06:32","2026-12-09T06:32","2026-12-10T06:33","2026-12-11T06:33","2026-12-12T06:34","2026-12-13T06:34"],
               "sunset":["2026-12-07T17:52","2026-12-08T17:53","2026-12-09T17:53","2026-12-10T17:53","2026-12-11T17:54","2026-12-12T17:54","2026-12-13T17:55"],
               "wind_speed_10m_max":[12,14,18,20,10,9,9]}}
        """.trimIndent()
        val air = """{"current":{"pm2_5":38.0,"pm10":62.0}}"""
        val w = WeatherMath.parse(forecast, air, "Jayanagar, Bengaluru", 0L, "ecmwf_ifs")
        assertEquals(19.4, w.now.temp, 0.01)
        assertEquals(24, w.hours.size)
        assertEquals(6, w.hours.first().time.hour) // starts at the current hour
        assertNull(w.hours[4].rainChance)          // 10:00 had no value
        assertEquals("2026-12-08", w.days.first().date.toString()) // yesterday dropped
        assertEquals(6, w.days.size)                // today + next five
        assertNull(w.days[4].rainChance)
        assertEquals(64, w.air!!.aqi)               // PM2.5 38 → 64 beats PM10 62 → 63
    }
}
