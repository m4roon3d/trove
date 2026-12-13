package com.keepsakeai.app.weather

import android.content.Context
import com.keepsakeai.app.context.DeviceContext
import com.keepsakeai.app.phone.PhoneAlbums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Weather for where the phone is, from Open-Meteo (free, no key) using ECMWF's IFS model, the strongest
 * open global model; air quality from Copernicus CAMS through Open-Meteo, shown on India's AQI scale.
 * The last reply is kept so the card shows instantly and works offline.
 */
object WeatherRepo {
    private val http by lazy { OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build() }
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("weather", Context.MODE_PRIVATE)

    private const val STALE_MS = 30 * 60_000L
    /** Live "now" is cheap: re-read it every 10 minutes. */
    private const val LIVE_STALE_MS = 10 * 60_000L
    private const val MOVED_KM = 5.0

    /** What was fetched last, or null. */
    fun cached(c: Context): Weather? {
        val p = prefs(c)
        val f = p.getString("forecast", null) ?: return null
        return runCatching {
            val w = WeatherMath.parse(f, p.getString("air", null), p.getString("place", null), p.getLong("at", 0L), p.getString("model", "ecmwf_ifs")!!)
            if (com.keepsakeai.app.data.preferences.ApiKeyStore(c).weatherKey.isBlank()) w
            else LiveNow.apply(w, LiveNow.parse(p.getString("live", null)))
        }.getOrNull()
    }

    /** Live current conditions for [lat],[lng] from WeatherAPI.com, when a key is set and the last copy is old. */
    private fun refreshLive(c: Context, lat: Double, lng: Double, force: Boolean) {
        val key = runCatching { com.keepsakeai.app.data.preferences.ApiKeyStore(c).weatherKey }.getOrDefault("")
        if (key.isBlank()) return
        val p = prefs(c)
        val lastLat = p.getFloat("live_lat", Float.NaN).toDouble()
        val moved = lastLat.isNaN() || PhoneAlbums.km(lat to lng, lastLat to p.getFloat("live_lng", 0f).toDouble()) > 2.0
        if (!force && !moved && System.currentTimeMillis() - p.getLong("live_at", 0L) < LIVE_STALE_MS) return
        val body = get(String.format(Locale.US, "https://api.weatherapi.com/v1/current.json?key=%s&q=%.4f,%.4f&aqi=no", key, lat, lng))
            ?.takeIf { LiveNow.parse(it) != null } ?: return
        p.edit().putString("live", body).putLong("live_at", System.currentTimeMillis())
            .putFloat("live_lat", lat.toFloat()).putFloat("live_lng", lng.toFloat()).apply()
    }

    /** Fetches again when the last reply is over 30 minutes old, the phone has moved more than 5 km, or [force]. */
    suspend fun refresh(c: Context, force: Boolean = false): Weather? = withContext(Dispatchers.IO) {
        val p = prefs(c)
        val lastLat = p.getFloat("lat", Float.NaN).toDouble()
        val lastLng = p.getFloat("lng", Float.NaN).toDouble()
        // In the background the phone may not hand out a position; then use where it last was.
        val here = DeviceContext.currentLatLng(c) ?: (if (lastLat.isNaN()) null else lastLat to lastLng) ?: return@withContext cached(c)
        val moved = lastLat.isNaN() || PhoneAlbums.km(here, lastLat to lastLng) > MOVED_KM
        val fresh = System.currentTimeMillis() - p.getLong("at", 0L) < STALE_MS
        refreshLive(c, here.first, here.second, force)
        if (!force && fresh && !moved) {
            // The forecast is fresh, but fill in the place name if the geocoder missed it last time.
            if (p.getString("place", null) == null) placeName(c, here.first, here.second)?.let { p.edit().putString("place", it).apply() }
            return@withContext cached(c)
        }

        val (lat, lng) = here
        val ll = String.format(Locale.US, "latitude=%.4f&longitude=%.4f", lat, lng)
        val base = "https://api.open-meteo.com/v1/forecast?$ll" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,wind_speed_10m,wind_direction_10m" +
            "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,is_day,wind_gusts_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,uv_index_max,sunrise,sunset,wind_speed_10m_max" +
            "&timezone=auto&forecast_days=7"
        // ECMWF first; if that model can't serve this spot, Open-Meteo's own best pick.
        var model = "ecmwf_ifs"
        var forecast = get("$base&models=ecmwf_ifs")?.takeIf { usable(it) }
        if (forecast == null) { model = "best_match"; forecast = get(base)?.takeIf { usable(it) } }
        if (forecast == null) return@withContext cached(c)
        // ECMWF has no rain chances of its own; borrow Open-Meteo's best pick for those when missing.
        if (model == "ecmwf_ifs") forecast = fillRainChances(forecast, base)

        val air = get("https://air-quality-api.open-meteo.com/v1/air-quality?$ll&current=pm2_5,pm10&timezone=auto")
        val place = placeName(c, lat, lng) ?: p.getString("place", null)?.takeIf { !moved }
        p.edit().putString("forecast", forecast).putString("air", air).putString("place", place).putString("model", model)
            .putLong("at", System.currentTimeMillis()).putFloat("lat", lat.toFloat()).putFloat("lng", lng.toFloat()).apply()
        cached(c)
    }

    // ── Somewhere else (a trip) ────────────────────────────────────

    /** The forecast for a place by name (a trip's destination), fetched at most every 3 hours per place. */
    suspend fun forecastFor(c: Context, place: String): Weather? = withContext(Dispatchers.IO) {
        val key = "trip_" + place.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "_")
        val p = prefs(c)
        val at = p.getLong("${key}_at", 0L)
        val saved = p.getString(key, null)
        if (saved != null && System.currentTimeMillis() - at < 3 * 3_600_000L) {
            return@withContext runCatching { WeatherMath.parse(saved, null, place, at, "ecmwf_ifs", maxDays = 16) }.getOrNull()
        }
        @Suppress("DEPRECATION")
        val ll = runCatching {
            android.location.Geocoder(c, Locale.ENGLISH).getFromLocationName(place, 1)?.firstOrNull()?.let { it.latitude to it.longitude }
        }.getOrNull() ?: return@withContext saved?.let { runCatching { WeatherMath.parse(it, null, place, at, "ecmwf_ifs", maxDays = 16) }.getOrNull() }
        val url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f", ll.first, ll.second) +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,wind_speed_10m,wind_direction_10m" +
            "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,is_day,wind_gusts_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,uv_index_max,sunrise,sunset,wind_speed_10m_max" +
            "&timezone=auto&forecast_days=16"
        val body = (get("$url&models=ecmwf_ifs")?.takeIf { usable(it) } ?: get(url)?.takeIf { usable(it) })
            ?: return@withContext saved?.let { runCatching { WeatherMath.parse(it, null, place, at, "ecmwf_ifs", maxDays = 16) }.getOrNull() }
        p.edit().putString(key, body).putLong("${key}_at", System.currentTimeMillis()).apply()
        runCatching { WeatherMath.parse(body, null, place, System.currentTimeMillis(), "ecmwf_ifs", maxDays = 16) }.getOrNull()
    }

    // ── Alerts ─────────────────────────────────────────────────────

    fun alertsOn(c: Context) = prefs(c).getBoolean("alerts_on", true)
    fun setAlertsOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("alerts_on", on).apply()

    private fun feedFile(c: Context) = java.io.File(c.cacheDir, "sachet_rss.xml")

    /** Re-reads the NDMA Sachet feed when the copy is over 30 minutes old. */
    suspend fun refreshOfficial(c: Context) = withContext(Dispatchers.IO) {
        val f = feedFile(c)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < STALE_MS) return@withContext
        get("https://sachet.ndma.gov.in/cap_public_website/rss/rss_india.xml")?.takeIf { "<item" in it }?.let { runCatching { f.writeText(it) } }
    }

    /** Forecast alerts plus official ones naming where you are (from the last copy of the feed; no network). */
    fun alerts(c: Context, w: Weather?): List<WeatherAlert> {
        if (w == null) return emptyList()
        val forecast = WeatherAlerts.fromForecast(w, java.time.LocalDateTime.now())
        val official = runCatching {
            val f = feedFile(c)
            if (!f.exists()) emptyList() else WeatherAlerts.officialFor(WeatherAlerts.parseFeed(f.readText()), WeatherAlerts.areaNames(w.place), System.currentTimeMillis())
        }.getOrDefault(emptyList())
        return official + forecast
    }

    /** Alerts not sent before; marks them sent. Keys older than three days are forgotten. */
    fun unsent(c: Context, alerts: List<WeatherAlert>): List<WeatherAlert> {
        val p = prefs(c)
        val now = System.currentTimeMillis()
        val sent = p.getStringSet("sent", emptySet()).orEmpty()
            .mapNotNull { e -> e.substringBefore('|').let { k -> e.substringAfter('|').toLongOrNull()?.let { k to it } } }
            .filter { now - it.second < 3 * 86_400_000L }.toMap().toMutableMap()
        val fresh = alerts.filter { it.key !in sent }
        fresh.forEach { sent[it.key] = now }
        p.edit().putStringSet("sent", sent.map { "${it.key}|${it.value}" }.toSet()).apply()
        return fresh
    }

    /** "Jayanagar, Bengaluru": area and town from the phone's geocoder (tried twice; it can be slow to wake). */
    private suspend fun placeName(c: Context, lat: Double, lng: Double): String? {
        repeat(2) {
            DeviceContext.placeNameAt(c, lat, lng)?.split(", ")?.filter { !it.equals("India", true) }?.take(2)?.joinToString(", ")
                ?.takeIf { it.isNotBlank() && !it.startsWith("lat ") }?.let { return it }
        }
        return null
    }

    private fun get(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", "trove-android").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()

    private fun usable(json: String) = runCatching {
        val o = org.json.JSONObject(json)
        o.has("current") && o.has("daily") && !o.getJSONObject("current").optDouble("temperature_2m").isNaN()
    }.getOrDefault(false)

    private fun fillRainChances(forecast: String, base: String): String = runCatching {
        val o = org.json.JSONObject(forecast)
        val daily = o.getJSONObject("daily")
        val hourly = o.getJSONObject("hourly")
        fun allNull(a: org.json.JSONArray?) = a == null || (0 until a.length()).all { a.isNull(it) }
        if (!allNull(daily.optJSONArray("precipitation_probability_max")) && !allNull(hourly.optJSONArray("precipitation_probability"))) return forecast
        val other = get(base)?.let { org.json.JSONObject(it) } ?: return forecast
        other.optJSONObject("daily")?.optJSONArray("precipitation_probability_max")?.let { daily.put("precipitation_probability_max", it) }
        other.optJSONObject("hourly")?.optJSONArray("precipitation_probability")?.let { hourly.put("precipitation_probability", it) }
        o.toString()
    }.getOrDefault(forecast)
}
