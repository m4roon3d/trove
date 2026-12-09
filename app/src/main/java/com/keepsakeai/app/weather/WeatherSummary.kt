package com.keepsakeai.app.weather

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The morning weather note, in plain friendly words: a headline with the day's low and high, then what the
 * day looks like, when rain might come, and anything worth knowing (wind, strong sun, poor air).
 * Pure, unit-tested.
 */
object WeatherSummary {
    data class Note(val title: String, val text: String)

    private val hourFmt = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)
    private fun at(t: LocalDateTime) = t.format(hourFmt).lowercase()

    private enum class Part(val label: String, val from: Int, val to: Int) {
        MORNING("morning", 6, 12), AFTERNOON("afternoon", 12, 17), EVENING("evening", 17, 22)
    }

    private fun wet(code: Int) = WeatherMath.sky(code).let {
        it == WeatherMath.Sky.RAIN || it == WeatherMath.Sky.HEAVY_RAIN || it == WeatherMath.Sky.DRIZZLE || it == WeatherMath.Sky.STORM
    }

    /** How a stretch of hours looks, in a word or two. */
    private fun look(hours: List<Hour>): String? {
        if (hours.isEmpty()) return null
        val skies = hours.map { WeatherMath.sky(it.code) }
        val rainy = hours.count { wet(it.code) && (it.rainChance ?: 50) >= 40 }
        return when {
            skies.any { it == WeatherMath.Sky.STORM } -> "stormy"
            rainy * 2 >= hours.size -> "rainy"
            skies.count { it == WeatherMath.Sky.FOG } * 2 >= hours.size -> "misty"
            skies.count { it == WeatherMath.Sky.CLEAR } * 2 >= hours.size -> "sunny"
            skies.count { it == WeatherMath.Sky.CLOUDY } * 2 >= hours.size -> "cloudy"
            else -> "partly cloudy"
        }
    }

    fun compose(w: Weather, now: LocalDateTime): Note? {
        val today = w.days.firstOrNull { it.date == now.toLocalDate() } ?: return null
        val hours = w.hours.filter { it.time.toLocalDate() == now.toLocalDate() && it.time.hour >= 6 }
        val lo = today.min.roundToInt()
        val hi = today.max.roundToInt()
        val parts = Part.entries.associateWith { p -> look(hours.filter { it.time.hour in p.from until p.to }) }

        // The first likely rain, and the first possible one.
        val likely = hours.firstOrNull { wet(it.code) && (it.rainChance ?: 0) >= 50 }
        val maybe = hours.firstOrNull { wet(it.code) && (it.rainChance ?: 0) >= 30 }
        val storm = hours.firstOrNull { WeatherMath.sky(it.code) == WeatherMath.Sky.STORM }
        val gust = hours.mapNotNull { it.gust }.maxOrNull() ?: 0.0
        val warmth = when {
            hi >= 36 -> "hot"; hi >= 31 -> "warm"; hi <= 18 -> "cold"; hi <= 23 -> "cool"; else -> null
        }

        // Headline.
        val main = parts.values.filterNotNull()
        val (emoji, head) = when {
            storm != null -> "⛈️" to "Thunderstorms likely ${partOf(storm)}"
            main.isNotEmpty() && main.all { it == "rainy" } -> "🌧️" to "A rainy day"
            likely != null -> "🌦️" to "Rain likely ${partOf(likely)}"
            main.isNotEmpty() && main.all { it == "sunny" } -> "☀️" to (warmth?.let { "Sunny and $it" } ?: "A sunny day")
            main.firstOrNull() == "misty" -> "🌫️" to "A misty start"
            main.count { it == "cloudy" } * 2 > main.size -> "☁️" to (warmth?.let { "Cloudy and $it" } ?: "A grey, cloudy day")
            gust >= 40 -> "💨" to "A windy day"
            else -> "⛅" to (warmth?.let { "Sun and cloud, $it" } ?: "A mix of sun and cloud")
        }
        val title = "$emoji $head · $lo° to $hi°"

        // Body.
        val lines = mutableListOf<String>()
        lines += shape(parts)
        val peak = hours.maxByOrNull { it.temp }
        lines += "Around $lo° early on, " + (peak?.let { "warming to $hi° by ${at(it.time)}." } ?: "up to $hi°.")
        when {
            storm != null -> lines += "Thunderstorms could roll in around ${at(storm.time)}; best to be indoors when they do."
            likely != null -> lines += "Rain looks likely from about ${at(likely.time)} (${likely.rainChance}%), so keep an umbrella handy."
            maybe != null -> lines += "There's a small chance of a shower around ${at(maybe.time)}."
            else -> lines += "No rain expected."
        }
        if (gust >= 40) lines += "It'll be breezy, with gusts up to ${gust.roundToInt()} km/h."
        today.uv?.takeIf { it >= 8 }?.let { lines += "The sun is strong around midday (UV ${it.roundToInt()}), so sunscreen is a good idea." }
        w.air?.takeIf { it.aqi > 100 }?.let { lines += "Air quality is ${it.label} (AQI ${it.aqi}); maybe go easy on outdoor exercise." }
        return Note(title, lines.joinToString(" "))
    }

    private fun partOf(h: Hour) = when (h.time.hour) {
        in 0..11 -> "this morning"; in 12..16 -> "this afternoon"; in 17..20 -> "this evening"; else -> "tonight"
    }

    /** "Sunny this morning, turning cloudy in the afternoon and rainy by evening." */
    private fun shape(parts: Map<Part, String?>): String {
        val known = parts.filterValues { it != null }.mapValues { it.value!! }
        if (known.isEmpty()) return ""
        val distinct = known.values.distinct()
        if (distinct.size == 1) return when (distinct[0]) {
            "sunny" -> "Clear skies all day."
            "cloudy" -> "Cloudy skies all day."
            "rainy" -> "Wet on and off through the day."
            "misty" -> "Misty for much of the day."
            "stormy" -> "Unsettled all day."
            else -> "Sun and cloud through the day."
        }
        val first = known.entries.first()
        val rest = known.entries.drop(1).filter { it.value != first.value }
        val turns = rest.mapIndexed { i, (p, v) -> (if (i == 0) "turning $v" else "$v") + if (p == Part.EVENING) " by evening" else " in the ${p.label}" }
        return first.value.replaceFirstChar { it.uppercase() } + " this ${first.key.label}" + (if (turns.isEmpty()) "" else ", " + turns.joinToString(" and ")) + "."
    }
}
