package com.keepsakeai.app.phone

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Albums trove makes on its own, without moving anything on the phone:
 * - trips: days spent away from home (from where photos were taken), named after the place or your trove trip;
 * - events: a burst of camera photos in a few hours on an ordinary day (a birthday, a festival evening);
 * - screenshots, sorted by what they show (bills, tickets, recipes, chats, shopping).
 * Pure, unit-tested.
 */
object PhoneAlbums {
    enum class Type { TRIP, EVENT, SCREENS }

    data class Album(val key: String, val type: Type, val title: String, val subtitle: String, val files: List<PhoneFile>) {
        val cover get() = files.firstOrNull { it.kind == "photo" } ?: files.first()
    }

    /** A trove trip with dates, so its album takes the trip's name. */
    data class KnownTrip(val name: String, val start: LocalDate, val end: LocalDate)

    private const val AWAY_KM = 40.0
    private const val EVENT_MIN = 12
    private const val EVENT_GAP_MS = 3L * 60 * 60 * 1000

    fun build(files: List<PhoneFile>, trips: List<KnownTrip>, zone: ZoneId = ZoneId.systemDefault()): List<Album> {
        val camera = files.filter { PhoneKinds.fromCamera(it) && it.takenAt > 0 }
        val home = home(camera)
        fun date(f: PhoneFile) = Instant.ofEpochMilli(f.takenAt).atZone(zone).toLocalDate()
        val byDay = camera.groupBy { date(it) }

        // Days away: most geotagged photos that day were taken far from home.
        val awayDays = byDay.filter { (_, fs) ->
            val tagged = fs.filter { it.lat != null && it.lng != null }
            home != null && tagged.isNotEmpty() && tagged.count { km(home, it.lat!! to it.lng!!) > AWAY_KM } * 2 > tagged.size
        }.keys.sorted()

        val albums = mutableListOf<Album>()
        val tripDays = mutableSetOf<LocalDate>()

        // Your trove trips first, so they keep their names.
        trips.forEach { t ->
            val days = generateSequence(t.start) { it.plusDays(1) }.takeWhile { !it.isAfter(t.end) }.toList()
            val fs = days.flatMap { byDay[it].orEmpty() }
            if (fs.size >= 3) {
                tripDays += days
                albums += Album("trip_${t.name}_${t.start}", Type.TRIP, t.name, range(t.start, t.end, fs.size), fs.sortedBy { it.takenAt })
            }
        }
        // Other runs of days away (a one-day gap is still the same trip).
        runs(awayDays.filter { it !in tripDays }).forEach { run ->
            val fs = run.flatMap { byDay[it].orEmpty() }
            if (fs.size < 5) return@forEach
            val name = fs.mapNotNull { it.place?.substringAfterLast(", ") }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "A trip"
            tripDays += run
            albums += Album("trip_${name}_${run.first()}", Type.TRIP, name, range(run.first(), run.last(), fs.size), fs.sortedBy { it.takenAt })
        }

        // Events: on other days, many photos close together in time.
        camera.filter { date(it) !in tripDays }.sortedBy { it.takenAt }.let { sorted ->
            val groups = mutableListOf<MutableList<PhoneFile>>()
            sorted.forEach { f ->
                val last = groups.lastOrNull()
                if (last != null && f.takenAt - last.last().takenAt <= EVENT_GAP_MS) last += f else groups += mutableListOf(f)
            }
            groups.filter { it.size >= EVENT_MIN }.forEach { g ->
                val d = date(g.first())
                val festival = com.keepsakeai.app.delight.Festivals.today(d)?.name?.takeIf { it != "Monsoon" }
                val place = g.mapNotNull { it.place }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                val hour = Instant.ofEpochMilli(g.first().takenAt).atZone(zone).hour
                val part = when (hour) { in 5..11 -> "morning"; in 12..16 -> "afternoon"; in 17..20 -> "evening"; else -> "night" }
                val title = festival ?: (d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)) + " " + part)
                val sub = listOfNotNull(if (festival != null) d.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) else null, place, "${g.size} photos")
                    .joinToString(" · ")
                albums += Album("event_${g.first().takenAt}", Type.EVENT, title, sub, g)
            }
        }

        // Screenshots by what they show.
        files.filter { PhoneKinds.isScreenshot(it) }.groupBy { screenshotTopic(it) }.forEach { (topic, fs) ->
            if (topic != null && fs.isNotEmpty()) {
                albums += Album("shots_$topic", Type.SCREENS, topic.replaceFirstChar { it.uppercase() }, "${fs.size} screenshots", fs.sortedByDescending { it.takenAt })
            }
        }

        val newestFirst = compareByDescending<Album> { a -> a.files.maxOf { it.takenAt } }
        return albums.filter { it.type != Type.SCREENS }.sortedWith(newestFirst) + albums.filter { it.type == Type.SCREENS }.sortedByDescending { it.files.size }
    }

    /** Camera photos taken on this day in earlier years, newest year first. */
    fun onThisDay(files: List<PhoneFile>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Int, List<PhoneFile>>> =
        files.filter { PhoneKinds.fromCamera(it) && it.kind == "photo" && it.takenAt > 0 }
            .map { it to Instant.ofEpochMilli(it.takenAt).atZone(zone).toLocalDate() }
            .filter { (_, d) -> d.month == today.month && d.dayOfMonth == today.dayOfMonth && d.year < today.year }
            .groupBy({ it.second.year }, { it.first })
            .toSortedMap(compareByDescending { it }).map { (y, fs) -> y to fs.sortedBy { it.takenAt } }

    /**
     * The best few of a set: one from each place (or each couple of hours when there's no place), the sharpest of each,
     * in time order, up to [max].
     */
    fun highlights(files: List<PhoneFile>, max: Int = 9): List<PhoneFile> {
        val photos = files.filter { it.kind == "photo" }.sortedBy { it.takenAt }
        if (photos.size <= max) return photos
        val groups = photos.groupBy { it.place ?: ("t" + it.takenAt / (2 * 3_600_000L)) }.values
        val picks = groups.map { g -> g.maxBy { it.sharpness ?: 0f } }.sortedByDescending { it.sharpness ?: 0f }.take(max)
        return picks.sortedBy { it.takenAt }
    }

    /** bills, tickets, recipes, chats, shopping, maps, or null when it's none of these (or not read yet). */
    fun screenshotTopic(f: PhoneFile): String? {
        val t = (f.text.orEmpty() + " " + f.name).lowercase(Locale.ROOT)
        if (t.isBlank()) return null
        fun any(vararg w: String) = w.any { it in t }
        return when {
            any("pnr", "boarding pass", "e-ticket", "booking id", "seat no", "coach", "departure", "flight", "bus ticket", "movie ticket", "bookmyshow", "irctc", "redbus") -> "tickets"
            any("invoice", "bill no", "bill amount", "total amount", "amount due", "receipt", "gst", "paid to", "transaction id", "upi ref", "payment successful") -> "bills"
            any("ingredients", "recipe", "tbsp", "tsp", "teaspoon", "tablespoon", "preheat", "cups of") -> "recipes"
            any("add to cart", "buy now", "add to bag", "free delivery", "amazon", "flipkart", "myntra", "meesho", "% off", "mrp") -> "shopping"
            any("directions", "google maps", "km away", "min drive", "route") -> "maps"
            any("typing…", "typing...", "online", "last seen", "whatsapp", "message", "delivered", "read ") -> "chats"
            else -> null
        }
    }

    /** Where most camera photos were taken (rounded to ~5 km): home. */
    fun home(camera: List<PhoneFile>): Pair<Double, Double>? =
        camera.mapNotNull { f -> if (f.lat != null && f.lng != null) (Math.round(f.lat * 20) / 20.0) to (Math.round(f.lng * 20) / 20.0) else null }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    fun km(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.first - a.first)
        val dLng = Math.toRadians(b.second - a.second)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.first)) * cos(Math.toRadians(b.first)) * sin(dLng / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }

    /** Sorted days into runs, allowing a one-day gap. */
    fun runs(days: List<LocalDate>): List<List<LocalDate>> {
        val out = mutableListOf<MutableList<LocalDate>>()
        days.sorted().forEach { d ->
            val last = out.lastOrNull()
            if (last != null && !d.isAfter(last.last().plusDays(2))) last += d else out += mutableListOf(d)
        }
        return out
    }

    private fun range(a: LocalDate, b: LocalDate, n: Int): String {
        val f = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        val y = DateTimeFormatter.ofPattern("yyyy", Locale.ENGLISH)
        val dates = if (a == b) a.format(f) + " " + a.format(y) else a.format(f) + " – " + b.format(f) + " " + b.format(y)
        return "$dates · $n photos"
    }
}
