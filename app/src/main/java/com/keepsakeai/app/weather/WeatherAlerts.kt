package com.keepsakeai.app.weather

import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** One alert: [key] stays the same for the same event, so it's sent once. */
data class WeatherAlert(
    val key: String,
    val title: String,
    val text: String,
    /** Thunderstorms, heavy rain, official warnings. */
    val severe: Boolean,
    /** From IMD / state disaster authorities via NDMA Sachet, not worked out from the forecast. */
    val official: Boolean = false,
    val link: String? = null,
)

/**
 * Alerts, from two places:
 * - the forecast: rain starting soon, heavy rain, thunderstorms, strong gusts, extreme heat, and an evening
 *   heads-up for a wet tomorrow;
 * - official warnings from India's NDMA Sachet feed (IMD, CWC, state disaster authorities) that name where you are.
 * Pure, unit-tested.
 */
object WeatherAlerts {
    private val hourFmt = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)
    private fun at(t: LocalDateTime) = t.format(hourFmt).lowercase()

    fun fromForecast(w: Weather, now: LocalDateTime): List<WeatherAlert> {
        val out = mutableListOf<WeatherAlert>()
        val next6 = w.hours.filter { it.time.isAfter(now.minusMinutes(59)) && !it.time.isAfter(now.plusHours(6)) }
        val next12 = w.hours.filter { it.time.isAfter(now.minusMinutes(59)) && !it.time.isAfter(now.plusHours(12)) }
        val day = now.toLocalDate()
        val rainingNow = WeatherMath.sky(w.now.code).let { it == WeatherMath.Sky.RAIN || it == WeatherMath.Sky.HEAVY_RAIN || it == WeatherMath.Sky.STORM } || w.now.precip >= 0.3

        next6.firstOrNull { WeatherMath.sky(it.code) == WeatherMath.Sky.STORM }?.let { h ->
            out += WeatherAlert("storm_${day}_${h.time.hour / 6}", "Thunderstorm around ${at(h.time)}",
                "Thunderstorms are expected near you around ${at(h.time)}. Stay indoors and away from trees during lightning.", severe = true)
        }
        next6.firstOrNull { it.rainMm >= 7.5 || WeatherMath.sky(it.code) == WeatherMath.Sky.HEAVY_RAIN }?.let { h ->
            out += WeatherAlert("heavy_${day}_${h.time.hour / 6}", "Heavy rain around ${at(h.time)}",
                "Heavy rain is expected around ${at(h.time)}" + (if (h.rainMm >= 1) " (about ${h.rainMm.roundToInt()} mm in that hour)." else ".") +
                    " Expect waterlogging and slow traffic.", severe = true)
        }
        if (!rainingNow && out.none { it.key.startsWith("heavy") || it.key.startsWith("storm") }) {
            next6.take(4).firstOrNull { (it.rainChance ?: 0) >= 60 && (it.rainMm >= 0.3 || isWet(it.code)) }?.let { h ->
                out += WeatherAlert("rain_${day}_${h.time.hour / 3}", "Rain likely around ${at(h.time)}",
                    "${h.rainChance}% chance of rain around ${at(h.time)}. Take an umbrella if you're heading out.", severe = false)
            }
        }
        next12.filter { (it.gust ?: 0.0) >= 60 }.maxByOrNull { it.gust ?: 0.0 }?.let { h ->
            out += WeatherAlert("wind_${day}", "Strong winds around ${at(h.time)}",
                "Gusts up to ${h.gust!!.roundToInt()} km/h are expected around ${at(h.time)}.", severe = true)
        }
        w.days.firstOrNull { it.date == day }?.takeIf { it.max >= 40 }?.let { d ->
            out += WeatherAlert("heat_$day", "Very hot today: up to ${d.max.roundToInt()}°",
                "It may reach ${d.max.roundToInt()}° today. Drink water and avoid the midday sun.", severe = true)
        }
        // Evening heads-up for tomorrow.
        if (now.hour >= 18) w.days.firstOrNull { it.date == day.plusDays(1) }?.takeIf { (it.rainChance ?: 0) >= 70 && it.rainMm >= 2 }?.let { d ->
            out += WeatherAlert("tomorrow_${d.date}", "Rain likely tomorrow",
                "${d.rainChance}% chance of rain tomorrow, about ${d.rainMm.roundToInt()} mm in all. " + WeatherMath.label(d.code) + ".", severe = false)
        }
        return out
    }

    private fun isWet(code: Int) = WeatherMath.sky(code).let {
        it == WeatherMath.Sky.RAIN || it == WeatherMath.Sky.HEAVY_RAIN || it == WeatherMath.Sky.DRIZZLE || it == WeatherMath.Sky.STORM
    }

    // ── Official warnings: NDMA Sachet RSS (all India) ──────────────

    data class FeedItem(val title: String, val link: String, val at: Long)

    private val item = Regex("<item>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private fun tag(block: String, name: String) =
        Regex("<$name[^>]*>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)?.groupValues?.get(1)
            ?.replace("<![CDATA[", "")?.replace("]]>", "")?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")
            ?.replace("&quot;", "\"")?.replace("&#39;", "'")?.trim()

    fun parseFeed(xml: String): List<FeedItem> = item.findAll(xml).mapNotNull { m ->
        val b = m.groupValues[1]
        val title = tag(b, "title") ?: return@mapNotNull null
        val at = tag(b, "pubDate")?.let { runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull() } ?: 0L
        FeedItem(title, tag(b, "link").orEmpty(), at)
    }.toList()

    private val aliases = mapOf(
        "bengaluru" to listOf("bangalore"), "mumbai" to listOf("bombay"), "chennai" to listOf("madras"), "kolkata" to listOf("calcutta"),
        "mysuru" to listOf("mysore"), "gurugram" to listOf("gurgaon"), "puducherry" to listOf("pondicherry"),
        "thiruvananthapuram" to listOf("trivandrum"), "kochi" to listOf("cochin"), "mangaluru" to listOf("mangalore"),
        "belagavi" to listOf("belgaum"), "vadodara" to listOf("baroda"), "prayagraj" to listOf("allahabad"),
    )

    /** Names to look for: your area, town and state (and old names like Bangalore). */
    fun areaNames(place: String?): List<String> {
        val parts = place?.split(",")?.map { it.trim() }?.filter { it.length >= 3 && !it.equals("India", true) }.orEmpty()
        return parts.flatMap { p -> listOf(p) + aliases[p.lowercase(Locale.ROOT)].orEmpty() }.map { it.lowercase(Locale.ROOT) }.distinct()
    }

    /** Official items from the last day and a half that name one of [names] (whole words). */
    fun officialFor(items: List<FeedItem>, names: List<String>, nowMs: Long): List<WeatherAlert> {
        if (names.isEmpty()) return emptyList()
        return items.filter { nowMs - it.at <= 36L * 3_600_000 }.filter { f ->
            val t = f.title.lowercase(Locale.ROOT)
            names.any { n -> Regex("\\b" + Regex.escape(n) + "\\b").containsMatchIn(t) }
        }.map { f ->
            val head = f.title.substringBefore(". ").take(80)
            WeatherAlert("sachet_" + f.link.substringAfter("identifier=", f.title.hashCode().toString()), "Official alert: $head", f.title,
                severe = true, official = true, link = f.link.takeIf { it.isNotBlank() }?.let { if (it.startsWith("http")) it else "https://sachet.ndma.gov.in/cap_public_website/$it" })
        }
    }
}
