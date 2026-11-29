package com.keepsakeai.app.travel

import java.net.URLEncoder
import java.time.LocalDate

/**
 * Booking links for places to stay. The AI only names stays; the links are built here, so they always open a real
 * search on the booking site (an AI-written hotel URL is often a dead page).
 *
 * Markers the AI writes:
 *  - [[stay: Name, Town | 2026-12-15 | 2]]  one stay; check-in date and nights are optional
 *  - [[stays: Town | 2026-12-15 | 2]]       "search all stays" line for the destination
 */
object StayLinks {
    private val stayMarker = Regex("""\[\[\s*stay\s*:\s*([^\]\[]{2,160}?)\s*]]""", RegexOption.IGNORE_CASE)
    private val staysMarker = Regex("""\[\[\s*stays\s*:\s*([^\]\[]{2,160}?)\s*]]""", RegexOption.IGNORE_CASE)

    const val DEFAULT_NIGHTS = 2

    data class Stay(val name: String, val query: String)

    data class Expanded(val text: String, val stays: List<Stay>)

    private data class Parts(val query: String, val checkIn: LocalDate?, val nights: Int)

    private fun parts(inner: String): Parts {
        val bits = inner.split('|').map { it.trim() }
        val date = bits.getOrNull(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val nights = bits.getOrNull(2)?.filter { it.isDigit() }?.toIntOrNull()?.coerceIn(1, 30) ?: DEFAULT_NIGHTS
        return Parts(bits[0], date, nights)
    }

    private fun enc(s: String) = URLEncoder.encode(s.trim(), "UTF-8").replace("+", "%20")

    fun booking(q: String, checkIn: LocalDate?, nights: Int = DEFAULT_NIGHTS): String =
        "https://www.booking.com/searchresults.html?ss=${enc(q)}&group_adults=2&no_rooms=1" +
            (checkIn?.let { "&checkin=$it&checkout=${it.plusDays(nights.toLong())}" } ?: "")

    fun agoda(q: String, checkIn: LocalDate?, nights: Int = DEFAULT_NIGHTS): String =
        "https://www.agoda.com/search?textToSearch=${enc(q)}&adults=2&rooms=1" +
            (checkIn?.let { "&checkIn=$it&los=$nights" } ?: "")

    /** MakeMyTrip's city page; its search needs an internal city code, so dates are picked on the page. */
    fun makeMyTrip(town: String): String =
        "https://www.makemytrip.com/hotels/${town.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')}-hotels.html"

    fun googleHotels(q: String): String = "https://www.google.com/travel/search?q=${enc(q)}"

    /** Turns stay markers into names with booking links, and lists the stays for the places chips. */
    fun expand(content: String): Expanded {
        val stays = LinkedHashMap<String, Stay>()
        val withStays = stayMarker.replace(content) { m ->
            val p = parts(m.groupValues[1])
            val name = p.query.substringBefore(',').trim().ifBlank { p.query }
            stays.getOrPut(p.query.lowercase()) { Stay(name, p.query) }
            "**$name** · [Booking.com](${booking(p.query, p.checkIn, p.nights)}) · [Agoda](${agoda(p.query, p.checkIn, p.nights)})" +
                " · [Google](${googleHotels(p.query)})"
        }
        val text = staysMarker.replace(withStays) { m ->
            val p = parts(m.groupValues[1])
            "Browse all stays: [Booking.com](${booking(p.query, p.checkIn, p.nights)}) · [Agoda](${agoda(p.query, p.checkIn, p.nights)})" +
                " · [MakeMyTrip](${makeMyTrip(p.query.substringBefore(','))}) · [Google Hotels](${googleHotels("hotels in ${p.query}")})"
        }
        return Expanded(text, stays.values.toList())
    }

    /** Asks the AI for a "Where to stay" section in this shape. */
    fun promptRule(today: LocalDate): String =
        "When the user is planning a trip or asks where to stay, add a **Where to stay** section: 3-5 real stays across " +
            "budget, mid-range and premium, each on its own bullet as [[stay: Name, Town | check-in | nights]] followed by " +
            "the area, the kind of stay and a rough price per night in INR. Write check-in as YYYY-MM-DD (today is $today; " +
            "use the next such date if only a day and month are given) and nights as a number; leave both out if no dates " +
            "are known. End the section with [[stays: Town | check-in | nights]] on its own line. Never write booking URLs yourself."
}
