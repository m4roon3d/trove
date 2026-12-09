package com.keepsakeai.app.weather

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** The weather for a trip's days, and what that means for packing. Pure, unit-tested. */
object TripWeather {
    /** The forecast days that fall inside the trip. */
    fun tripDays(w: Weather, start: LocalDate, end: LocalDate): List<Day> = w.days.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }

    fun packing(days: List<Day>): List<String> {
        if (days.isEmpty()) return emptyList()
        val lo = days.minOf { it.min }
        val hi = days.maxOf { it.max }
        val wet = days.filter { (it.rainChance ?: 0) >= 50 || it.rainMm >= 3 }
        val uv = days.mapNotNull { it.uv }.maxOrNull() ?: 0.0
        val windy = days.mapNotNull { it.windMax }.maxOrNull() ?: 0.0
        val out = mutableListOf<String>()
        when {
            lo < 8 -> out += "A warm jacket, thermals and something for your head: nights drop to ${lo.roundToInt()}°"
            lo < 14 -> out += "A jacket or fleece for cold evenings (down to ${lo.roundToInt()}°)"
            lo < 19 -> out += "A light layer for the evenings (around ${lo.roundToInt()}°)"
        }
        if (wet.isNotEmpty()) out += "An umbrella or rain jacket: rain likely on ${wet.joinToString(", ") { it.date.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)) }}" +
            if (wet.size >= 2) ", plus shoes that can get wet" else ""
        if (hi >= 32) out += "Light, breathable clothes and water: up to ${hi.roundToInt()}°"
        if (uv >= 8) out += "Sunscreen, sunglasses and a cap (UV ${uv.roundToInt()})"
        if (windy >= 35) out += "A windproof layer: gusty, up to ${windy.roundToInt()} km/h"
        return out
    }

    /** "Kodaikanal, Sat 19 Dec – Mon 21 Dec: 9° to 19°, rain likely on Sun." */
    fun headline(place: String, days: List<Day>): String {
        if (days.isEmpty()) return place
        val f = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
        val span = if (days.size == 1) days.first().date.format(f) else days.first().date.format(f) + " – " + days.last().date.format(f)
        val wet = days.filter { (it.rainChance ?: 0) >= 50 }.map { it.date.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)) }
        return "$place, $span: ${days.minOf { it.min }.roundToInt()}° to ${days.maxOf { it.max }.roundToInt()}°" +
            (if (wet.isNotEmpty()) ", rain likely on ${wet.joinToString(", ")}" else ", mostly dry") + "."
    }
}
