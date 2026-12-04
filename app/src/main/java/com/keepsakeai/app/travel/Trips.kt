package com.keepsakeai.app.travel

import android.content.Context
import com.keepsakeai.app.cover.CoverPhotos
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.explore.Explorations
import com.keepsakeai.app.intents.IntentActions
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Trip mode: a trip card (tagged "trip", with a plan) becomes a trip with dates, a countdown, a day-by-day plan,
 * bookings, a packing list and its spends. Pure parts here are unit-tested; the store keeps what you set.
 */
object Trips {
    data class Trip(val memoryId: Long, val destination: String, val start: LocalDate?, val end: LocalDate?) {
        val days: Int get() = if (start != null && end != null) (ChronoUnit.DAYS.between(start, end).toInt() + 1).coerceAtLeast(1) else 0
    }

    sealed interface Status {
        data object NoDates : Status
        data class Ahead(val daysToGo: Long) : Status
        data class OnTrip(val day: Int, val of: Int) : Status
        data object Done : Status
    }

    fun plan(m: MemoryEntity): String? =
        Explorations.split(m.rawContent).second.firstOrNull { it.question.startsWith("${IntentActions.TRIP_PLAN}: ") }?.answer

    fun isTrip(m: MemoryEntity): Boolean = plan(m) != null && CoverPhotos.subject(m) != null

    private val stayDates = Regex("""checkin=(\d{4}-\d{2}-\d{2})&checkout=(\d{4}-\d{2}-\d{2})""")
    private val flightDate = Regex("""%20on%20(\d{4}-\d{2}-\d{2})\)""")

    /** Dates from the plan's booking links: the stay's check-in to check-out, or the travel date. */
    fun datesFromPlan(plan: String): Pair<LocalDate, LocalDate>? {
        stayDates.find(plan)?.let { m ->
            val a = runCatching { LocalDate.parse(m.groupValues[1]) }.getOrNull()
            val b = runCatching { LocalDate.parse(m.groupValues[2]) }.getOrNull()
            if (a != null && b != null && !b.isBefore(a)) return a to b
        }
        return flightDate.find(plan)?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { it to it.plusDays(1) }
    }

    fun of(m: MemoryEntity, set: Pair<LocalDate, LocalDate>? = null): Trip? {
        val dest = CoverPhotos.subject(m) ?: return null
        val dates = set ?: plan(m)?.let { datesFromPlan(it) }
        return Trip(m.id, dest, dates?.first, dates?.second)
    }

    fun status(t: Trip, today: LocalDate): Status = when {
        t.start == null || t.end == null -> Status.NoDates
        today.isBefore(t.start) -> Status.Ahead(ChronoUnit.DAYS.between(today, t.start))
        today.isAfter(t.end) -> Status.Done
        else -> Status.OnTrip(ChronoUnit.DAYS.between(t.start, today).toInt() + 1, t.days)
    }

    /** The plan's places split across the days, in order: day 1 gets the first share, and so on. */
    fun <T> forDay(spots: List<T>, day: Int, days: Int): List<T> {
        if (spots.isEmpty() || days <= 0 || day !in 1..days) return emptyList()
        val per = (spots.size + days - 1) / days
        return spots.drop((day - 1) * per).take(per)
    }

    /** Spends between the first and last day of the trip (not transfers or investments). */
    fun spends(all: List<ExpenseEntity>, t: Trip, zone: ZoneId = ZoneId.systemDefault()): List<ExpenseEntity> {
        val from = t.start?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: return emptyList()
        val to = t.end?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: return emptyList()
        return all.filter { it.type == TxnType.EXPENSE && it.timestamp in from until to }.sortedBy { it.timestamp }
    }

    /** Tickets, bookings and notes about the trip: cards that mention the destination, other than the trip card. */
    fun bookings(all: List<MemoryEntity>, t: Trip): List<MemoryEntity> = all.filter { m ->
        m.id != t.memoryId && "${m.title} ${m.aiSummary} ${m.rawContent.take(3000)}".contains(t.destination, ignoreCase = true)
    }.sortedByDescending { it.createdAt }.take(12)

    /** Packing basics when the AI isn't available; hill stations get warm layers. */
    fun defaultPacking(destination: String, hills: Boolean): List<String> = buildList {
        addAll(listOf("Phone charger and power bank", "ID cards", "Medicines", "Toiletries", "Clothes for each day", "Comfortable walking shoes"))
        if (hills) addAll(listOf("Light jacket or sweater", "Umbrella or raincoat")) else addAll(listOf("Sunscreen", "Sunglasses and cap"))
        add("Snacks and a water bottle")
    }

    fun lines(text: String): List<String> = text.lines().map { it.trim().trimStart('-', '*', '•', ' ').replace("**", "").trim() }
        .filter { it.length in 2..60 && !it.endsWith(":") }.distinct().take(16)

    // --- what you set: dates, packing, what was sent ---

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("trips", Context.MODE_PRIVATE)

    fun setDates(c: Context, id: Long, start: LocalDate, end: LocalDate) =
        prefs(c).edit().putString("dates_$id", "$start|$end").apply()

    fun storedDates(c: Context, id: Long): Pair<LocalDate, LocalDate>? = prefs(c).getString("dates_$id", null)?.split('|')?.let {
        runCatching { LocalDate.parse(it[0]) to LocalDate.parse(it[1]) }.getOrNull()
    }

    fun tripFor(c: Context, m: MemoryEntity): Trip? = if (!isTrip(m)) null else of(m, storedDates(c, m.id))

    data class PackItem(val text: String, val done: Boolean)

    fun packing(c: Context, id: Long): List<PackItem>? = prefs(c).getString("pack_$id", null)?.let { s ->
        runCatching { val a = JSONArray(s); List(a.length()) { i -> a.getJSONObject(i).let { PackItem(it.getString("t"), it.optBoolean("d")) } } }.getOrNull()
    }

    fun savePacking(c: Context, id: Long, items: List<PackItem>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("t", it.text).put("d", it.done)) }
        prefs(c).edit().putString("pack_$id", a.toString()).apply()
    }

    fun sentDay(c: Context, id: Long, date: LocalDate) = prefs(c).getBoolean("sent_${id}_$date", false)
    fun markSentDay(c: Context, id: Long, date: LocalDate) = prefs(c).edit().putBoolean("sent_${id}_$date", true).apply()

    fun dateOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
