package com.keepsakeai.app.weather

import org.json.JSONObject
import kotlin.math.abs

/**
 * Live current conditions from WeatherAPI.com (station and realtime blend), laid over the model's "now".
 * The forecast, hours and days stay ECMWF.
 */
object LiveNow {
    /** Live readings older than this aren't shown as live. */
    const val MAX_AGE_MS = 90 * 60_000L
    /** A live reading this far from the model is treated as broken data. */
    private const val SANITY_C = 15.0

    data class Reading(val now: Now, val observedAt: Long)

    fun parse(json: String?): Reading? = runCatching {
        val c = JSONObject(json ?: return null).getJSONObject("current")
        val now = Now(
            temp = c.getDouble("temp_c"),
            feels = c.optDouble("feelslike_c", c.getDouble("temp_c")),
            humidity = c.optInt("humidity", 0),
            wind = c.optDouble("wind_kph", 0.0),
            windDir = c.optInt("wind_degree", 0),
            code = wmo(c.getJSONObject("condition").optInt("code", 1000)),
            isDay = c.optInt("is_day", 1) == 1,
            precip = c.optDouble("precip_mm", 0.0),
        )
        Reading(now, c.optLong("last_updated_epoch", 0L) * 1000L)
    }.getOrNull()

    /** [w] with its "now" from [live] when that's recent and believable; otherwise [w] as it is. */
    fun apply(w: Weather, live: Reading?, nowMs: Long = System.currentTimeMillis()): Weather {
        if (live == null || live.observedAt <= 0L || nowMs - live.observedAt > MAX_AGE_MS) return w
        if (abs(live.now.temp - w.now.temp) > SANITY_C) return w
        return w.copy(now = live.now, liveAt = live.observedAt)
    }

    /** WeatherAPI.com condition codes to the WMO codes the rest of trove uses. */
    fun wmo(code: Int): Int = when (code) {
        1000 -> 0
        1003 -> 2
        1006, 1009 -> 3
        1030, 1135, 1147 -> 45
        1150, 1153 -> 51
        1072, 1168, 1171 -> 56
        1063, 1180, 1183 -> 61
        1186, 1189 -> 63
        1192, 1195 -> 65
        1198, 1201 -> 66
        1066, 1210, 1213 -> 71
        1216, 1219 -> 73
        1114, 1117, 1222, 1225 -> 75
        1237, 1261, 1264 -> 77
        1069, 1204, 1207, 1249, 1252 -> 68
        1240 -> 80
        1243 -> 81
        1246 -> 82
        1255, 1258 -> 85
        1087, 1273, 1276, 1279, 1282 -> 95
        else -> 3
    }
}
