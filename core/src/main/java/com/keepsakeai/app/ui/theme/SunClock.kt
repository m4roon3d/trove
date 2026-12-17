package com.keepsakeai.app.ui.theme

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Sunrise and sunset for the Auto theme: dark from sunset to sunrise where you are.
 * NOAA's approximation, good to a couple of minutes. Pure and unit-tested.
 */
object SunClock {
    /** Used before trove knows where you are (and near the poles): a typical Indian evening and morning. */
    val FALLBACK_DARK_FROM: LocalTime = LocalTime.of(18, 30)
    val FALLBACK_LIGHT_FROM: LocalTime = LocalTime.of(6, 30)

    /** Sunrise and sunset in [zone] on [date], or null if the sun doesn't rise or set that day. */
    fun times(date: LocalDate, lat: Double, lng: Double, zone: ZoneId): Pair<LocalTime, LocalTime>? {
        val g = 2 * PI / 365 * (date.dayOfYear - 1)
        val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) +
            0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val latR = Math.toRadians(lat)
        val x = cos(Math.toRadians(90.833)) / (cos(latR) * cos(decl)) - tan(latR) * tan(decl)
        if (x < -1 || x > 1) return null
        val ha = Math.toDegrees(acos(x))
        fun at(utcMinutes: Double): LocalTime {
            val midnight = date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant()
            return Instant.ofEpochMilli(midnight.toEpochMilli() + (utcMinutes * 60_000).toLong()).atZone(zone).toLocalTime()
        }
        return at(720 - 4 * (lng + ha) - eq) to at(720 - 4 * (lng - ha) - eq)
    }

    /** When it turns light and dark today: the sun's times, or the fallback. */
    fun window(now: ZonedDateTime, lat: Double?, lng: Double?): Pair<LocalTime, LocalTime> =
        (if (lat != null && lng != null) times(now.toLocalDate(), lat, lng, now.zone) else null)
            ?: (FALLBACK_LIGHT_FROM to FALLBACK_DARK_FROM)

    fun isNight(now: ZonedDateTime, lat: Double?, lng: Double?): Boolean {
        val (rise, set) = window(now, lat, lng)
        val t = now.toLocalTime()
        return t >= set || t < rise
    }
}
