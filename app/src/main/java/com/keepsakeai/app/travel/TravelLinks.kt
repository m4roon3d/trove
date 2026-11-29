package com.keepsakeai.app.travel

import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Booking links for getting somewhere by air, train or road. Like [StayLinks], the AI only names the route and
 * trove builds the links, so they open a real search.
 *
 * Marker the AI writes: [[go: air|train|road | From | To | YYYY-MM-DD | BLR-SXV]]
 * (date optional; the airport codes are only used for air).
 */
object TravelLinks {
    private val marker = Regex("""\[\[\s*go\s*:\s*([^\]\[]{2,200}?)\s*]]""", RegexOption.IGNORE_CASE)
    private val iataPair = Regex("^([A-Z]{3})-([A-Z]{3})$")

    /** redBus names some cities by their older names in its URLs. */
    private val busCity = mapOf("bengaluru" to "bangalore", "mysuru" to "mysore", "mangaluru" to "mangalore", "gurugram" to "gurgaon")

    private fun enc(s: String) = URLEncoder.encode(s.trim(), "UTF-8").replace("+", "%20")
    private fun slug(s: String) = s.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    fun googleFlights(from: String, to: String, date: LocalDate?): String =
        "https://www.google.com/travel/flights?q=${enc("Flights from $from to $to" + (date?.let { " on $it" } ?: ""))}"

    /** Needs both airport codes and a date; null otherwise. */
    fun makeMyTripFlights(codes: String?, date: LocalDate?): String? {
        val m = codes?.trim()?.uppercase()?.let { iataPair.matchEntire(it) } ?: return null
        date ?: return null
        val d = date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        return "https://www.makemytrip.com/flight/search?itinerary=${m.groupValues[1]}-${m.groupValues[2]}-$d&tripType=O&paxType=A-1_C-0_I-0&intl=false&cabinClass=E"
    }

    const val IRCTC = "https://www.irctc.co.in/nget/train-search"

    fun trainTimes(from: String, to: String): String = "https://www.google.com/search?q=${enc("trains from $from to $to")}"

    fun drive(from: String, to: String): String =
        "https://www.google.com/maps/dir/?api=1&origin=${enc(from)}&destination=${enc(to)}&travelmode=driving"

    fun redBus(from: String, to: String): String {
        fun city(c: String) = slug(c).let { busCity[it] ?: it }
        return "https://www.redbus.in/bus-tickets/${city(from)}-to-${city(to)}"
    }

    fun expand(content: String): String = marker.replace(content) { m ->
        val bits = m.groupValues[1].split('|').map { it.trim() }
        val mode = bits[0].lowercase()
        val from = bits.getOrNull(1).orEmpty()
        val to = bits.getOrNull(2).orEmpty()
        if (from.isBlank() || to.isBlank()) return@replace ""
        val date = bits.getOrNull(3)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        when (mode) {
            "air", "flight", "fly" -> "**Fly $from → $to** · [Google Flights](${googleFlights(from, to, date)})" +
                (makeMyTripFlights(bits.getOrNull(4), date)?.let { " · [MakeMyTrip]($it)" } ?: "")
            "train", "rail" -> "**Train $from → $to** · [IRCTC]($IRCTC) · [Train times](${trainTimes(from, to)})"
            "road", "bus", "car", "drive" -> "**Road $from → $to** · [Route](${drive(from, to)}) · [Buses on redBus](${redBus(from, to)})"
            else -> "**$from → $to**"
        }
    }

    /** Asks the AI for a "Getting there" section in this shape. */
    fun promptRule(today: LocalDate): String =
        "When the user is planning a trip, add a **Getting there** section from where they are: one bullet for each sensible " +
            "way (air, train, road), each starting with [[go: mode | From city | To city | travel date | codes]] where mode is " +
            "air, train or road, the date is YYYY-MM-DD (today is $today; leave it out if unknown) and codes is the two IATA " +
            "airport codes as FROM-TO for air only. For air and train use the nearest airport or station town as To. After the " +
            "marker add the airport or station, rough journey time and rough fare in INR. Never write booking URLs yourself."
}
