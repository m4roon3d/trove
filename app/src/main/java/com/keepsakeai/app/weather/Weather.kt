package com.keepsakeai.app.weather

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** What the weather card shows. Built from Open-Meteo's forecast and air-quality replies. */
data class Weather(
    val place: String?,
    val fetchedAt: Long,
    val now: Now,
    val hours: List<Hour>,
    val days: List<Day>,
    val air: Air?,
    val model: String,
    /** When "now" is a live reading (WeatherAPI.com), its observation time; null when it's the model. */
    val liveAt: Long? = null,
)

data class Now(
    val temp: Double, val feels: Double, val humidity: Int, val wind: Double, val windDir: Int,
    val code: Int, val isDay: Boolean, val precip: Double,
)

data class Hour(
    val time: LocalDateTime, val temp: Double, val rainChance: Int?, val code: Int, val isDay: Boolean,
    val rainMm: Double = 0.0, val gust: Double? = null,
)

data class Day(
    val date: LocalDate, val code: Int, val max: Double, val min: Double, val rainChance: Int?, val rainMm: Double,
    val uv: Double?, val sunrise: LocalDateTime?, val sunset: LocalDateTime?, val windMax: Double?,
)

/** Air quality on India's national scale (CPCB), from PM2.5 and PM10. */
data class Air(val aqi: Int, val label: String, val pm25: Double?, val pm10: Double?)

/** Pure parsing and scales, unit-tested. */
object WeatherMath {

    enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, HEAVY_RAIN, STORM, SNOW }

    /** WMO weather codes as Open-Meteo sends them. */
    fun sky(code: Int): Sky = when (code) {
        0, 1 -> Sky.CLEAR
        2 -> Sky.PARTLY
        3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        51, 53, 55, 56, 57 -> Sky.DRIZZLE
        61, 63, 80, 81, 66 -> Sky.RAIN
        65, 67, 82 -> Sky.HEAVY_RAIN
        95, 96, 99 -> Sky.STORM
        71, 73, 75, 77, 85, 86 -> Sky.SNOW
        else -> Sky.CLOUDY
    }

    fun label(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61 -> "Light rain"
        63 -> "Rain"
        65 -> "Heavy rain"
        66, 67 -> "Freezing rain"
        71, 73, 75, 77 -> "Snow"
        80 -> "Light showers"
        81 -> "Showers"
        82 -> "Heavy showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm with hail"
        else -> "—"
    }

    private val pm25 = listOf(0.0 to 30.0, 30.0 to 60.0, 60.0 to 90.0, 90.0 to 120.0, 120.0 to 250.0, 250.0 to 380.0)
    private val pm10 = listOf(0.0 to 50.0, 50.0 to 100.0, 100.0 to 250.0, 250.0 to 350.0, 350.0 to 430.0, 430.0 to 510.0)
    private val bands = listOf(0 to 50, 51 to 100, 101 to 200, 201 to 300, 301 to 400, 401 to 500)
    private val names = listOf("good", "satisfactory", "moderate", "poor", "very poor", "severe")

    private fun subIndex(c: Double, table: List<Pair<Double, Double>>): Int {
        val i = table.indexOfFirst { c <= it.second }.let { if (it < 0) table.lastIndex else it }
        val (lo, hi) = table[i]
        val (ilo, ihi) = bands[i]
        val v = ilo + (ihi - ilo) * ((c.coerceAtMost(hi) - lo) / (hi - lo))
        return v.roundToInt().coerceIn(0, 500)
    }

    /** India's AQI is the worse of the pollutant sub-indices. */
    fun indianAqi(pm25: Double?, pm10: Double?): Air? {
        val subs = listOfNotNull(pm25?.let { subIndex(it, this.pm25) }, pm10?.let { subIndex(it, this.pm10) })
        val aqi = subs.maxOrNull() ?: return null
        return Air(aqi, aqiLabel(aqi), pm25, pm10)
    }

    fun aqiLabel(aqi: Int) = names[bands.indexOfFirst { aqi <= it.second }.let { if (it < 0) names.lastIndex else it }]

    fun uvLabel(uv: Double) = when {
        uv < 3 -> "low"; uv < 6 -> "moderate"; uv < 8 -> "high"; uv < 11 -> "very high"; else -> "extreme"
    }

    fun compass(deg: Int) = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg % 360) + 360) % 360 + 22) / 45 % 8]

    /** Parses Open-Meteo's forecast reply: current, the next [hoursAhead] hours, and today plus the next five days. */
    fun parse(forecast: String, airJson: String?, place: String?, fetchedAt: Long, model: String, hoursAhead: Int = 24, maxDays: Int = 6): Weather {
        val root = JSONObject(forecast)
        val cur = root.getJSONObject("current")
        val now = Now(
            temp = cur.optDouble("temperature_2m"), feels = cur.optDouble("apparent_temperature", cur.optDouble("temperature_2m")),
            humidity = cur.optInt("relative_humidity_2m"), wind = cur.optDouble("wind_speed_10m", 0.0),
            windDir = cur.optInt("wind_direction_10m"), code = cur.optInt("weather_code"), isDay = cur.optInt("is_day", 1) == 1,
            precip = cur.optDouble("precipitation", 0.0),
        )
        val nowTime = LocalDateTime.parse(cur.getString("time"))

        val h = root.getJSONObject("hourly")
        val ht = h.getJSONArray("time")
        val hours = (0 until ht.length()).map { i ->
            Hour(
                time = LocalDateTime.parse(ht.getString(i)),
                temp = h.getJSONArray("temperature_2m").optDouble(i),
                rainChance = h.optJSONArray("precipitation_probability")?.let { a -> if (a.isNull(i)) null else a.optInt(i) },
                code = h.getJSONArray("weather_code").optInt(i),
                isDay = h.optJSONArray("is_day")?.optInt(i, 1) == 1,
                rainMm = h.optJSONArray("precipitation")?.let { a -> if (a.isNull(i)) 0.0 else a.optDouble(i, 0.0) } ?: 0.0,
                gust = h.optJSONArray("wind_gusts_10m")?.let { a -> if (a.isNull(i)) null else a.optDouble(i) },
            )
        }.filter { !it.time.isBefore(nowTime.withMinute(0)) && !it.temp.isNaN() }.take(hoursAhead)

        val d = root.getJSONObject("daily")
        val dt = d.getJSONArray("time")
        fun dbl(key: String, i: Int) = d.optJSONArray(key)?.let { if (it.isNull(i)) null else it.optDouble(i) }
        fun time(key: String, i: Int) = d.optJSONArray(key)?.let { if (it.isNull(i)) null else runCatching { LocalDateTime.parse(it.getString(i)) }.getOrNull() }
        val days = (0 until dt.length()).map { i ->
            Day(
                date = LocalDate.parse(dt.getString(i)), code = d.getJSONArray("weather_code").optInt(i),
                max = d.getJSONArray("temperature_2m_max").optDouble(i), min = d.getJSONArray("temperature_2m_min").optDouble(i),
                rainChance = dbl("precipitation_probability_max", i)?.roundToInt(), rainMm = dbl("precipitation_sum", i) ?: 0.0,
                uv = dbl("uv_index_max", i), sunrise = time("sunrise", i), sunset = time("sunset", i), windMax = dbl("wind_speed_10m_max", i),
            )
        }.filter { !it.max.isNaN() && !it.date.isBefore(nowTime.toLocalDate()) }.take(maxDays)

        val air = airJson?.let { a ->
            runCatching {
                val c = JSONObject(a).getJSONObject("current")
                indianAqi(c.optDouble("pm2_5").takeIf { !it.isNaN() }, c.optDouble("pm10").takeIf { !it.isNaN() })
            }.getOrNull()
        }
        return Weather(place, fetchedAt, now, hours, days, air, model)
    }
}
