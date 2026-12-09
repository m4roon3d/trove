package com.keepsakeai.app.widget

import android.content.Context
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.calendar.CalendarReader
import com.keepsakeai.app.capture.Deliveries
import com.keepsakeai.app.capture.LiveOrders
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.data.preferences.EntityStore
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.app.data.preferences.TodoStore
import com.keepsakeai.app.expiry.Expiries
import com.keepsakeai.app.people.PeopleNudges
import com.keepsakeai.app.travel.Trips
import com.keepsakeai.app.weather.Weather
import com.keepsakeai.app.weather.WeatherMath
import com.keepsakeai.app.weather.WeatherRepo
import com.keepsakeai.app.worker.CalendarAndTravelAggregator
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Gathers what trove knows into [GlanceBrain.Input]. Every source is optional: one failing never blanks the widget. */
object GlanceSources {
    private const val HOUR = 60 * 60_000L
    private const val DAY = 24 * HOUR

    suspend fun input(app: MindSpaceApp, weather: Weather?, now: Long = System.currentTimeMillis()): GlanceBrain.Input {
        val zone = ZoneId.systemDefault()
        val today = GlanceBrain.day(now, zone)
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()

        val cal = runCatching { CalendarReader.events(app, start, start + 2 * DAY) }.getOrDefault(emptyList())
        val calToday = cal.filter { GlanceBrain.day(it.begin, zone) == today || (it.begin < start && it.end > now) }
            .map { GlanceBrain.Event(it.id, it.title, it.begin, it.end, it.allDay, it.location, it.meetingLink()) }
        val calTomorrow = cal.filter { GlanceBrain.day(it.begin, zone) == today.plusDays(1) }
        val reminders = runCatching { ReminderStore(app).all() }.getOrDefault(emptyList()).filter { it.status != "dismissed" }
        val memories = runCatching { app.database.dao().getRecentMemories(200) }.getOrDefault(emptyList())
        val memById = memories.associateBy { it.id }

        // Bookings: reminders whose capture is a ticket.
        val tickets = reminders.filter { it.atMillis in (now - HOUR)..(now + 36 * HOUR) && it.hasTime }.mapNotNull { r ->
            val m = memById[r.memoryId] ?: return@mapNotNull null
            val h = runCatching { CalendarAndTravelAggregator.extractTravelHighlight("${m.title}\n${m.rawContent}") }.getOrNull() ?: return@mapNotNull null
            GlanceBrain.Ticket(r.id, h.carrier, h.pnrOrFlight, r.atMillis, m.id)
        }
        val ticketIds = tickets.map { it.id }.toSet()

        // Reminders today, unless the calendar already has the same thing.
        val fromReminders = reminders.filter {
            it.kind != "due" && !Expiries.isExpiry(it) && it.id !in ticketIds && it.isUpcoming(now) && GlanceBrain.day(it.atMillis, zone) == today
        }.filterNot { r -> calToday.any { e -> kotlin.math.abs(e.begin - r.atMillis) < 2 * HOUR && sameThing(e.title, r.title) } }
            .map { r -> GlanceBrain.Event(r.id, r.title, r.atMillis, r.atMillis + HOUR, !r.hasTime, reminderId = r.id, memoryId = r.memoryId) }

        val dues = reminders.filter { it.kind == "due" }.map { GlanceBrain.Due(it.id, it.title, it.atMillis) }
        val tasks = runCatching { TodoStore(app).all() }.getOrDefault(emptyList()).filter { !it.done }
            .filterNot { t -> dues.any { it.id == t.id || sameThing(it.title, t.text) } }
            .map { GlanceBrain.Task(it.id, it.text, it.due) }

        val expenses = runCatching { app.database.dao().observeAllExpenses().first() }.getOrDefault(emptyList()).filter { it.type == TxnType.EXPENSE }
        val monthStart = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val todays = expenses.filter { it.timestamp >= start }
        val usual = expenses.filter { it.timestamp in (start - 30 * DAY) until start }.sumOf { it.amount } / 30.0
        val big = todays.maxByOrNull { it.amount }?.takeIf { it.amount >= 2000 && it.amount >= 3 * usual }

        val trips = memories.filter { runCatching { Trips.isTrip(it) }.getOrDefault(false) }.mapNotNull { m ->
            val t = Trips.tripFor(app, m) ?: return@mapNotNull null
            val pack = runCatching { Trips.packing(app, m.id) }.getOrNull().orEmpty()
            when (val s = Trips.status(t, today)) {
                is Trips.Status.Ahead -> GlanceBrain.Trip(m.id, t.destination, s.daysToGo, null, null, pack.count { it.done }, pack.size)
                is Trips.Status.OnTrip -> GlanceBrain.Trip(m.id, t.destination, null, s.day, s.of)
                else -> null
            }
        }

        val birthdays = runCatching {
            PeopleNudges.birthdays(EntityStore(app).all(), now, 3).map { GlanceBrain.Birthday(it.entity.name, it.daysAway, it.memoryId.takeIf { id -> id > 0 }) }
        }.getOrDefault(emptyList())

        val (penalty, snoozed) = GlanceMemory.learned(app, now)
        return GlanceBrain.Input(
            now = now, zone = zone,
            currency = app.apiKeyStore.defaultCurrency.ifBlank { "INR" },
            events = (calToday + fromReminders).sortedBy { it.begin },
            tomorrowFirst = calTomorrow.firstOrNull { !it.allDay }?.let { GlanceBrain.Event(it.id, it.title, it.begin, it.end, false, it.location, it.meetingLink()) }
                ?: calTomorrow.firstOrNull()?.let { GlanceBrain.Event(it.id, it.title, it.begin, it.end, true) },
            tasks = tasks,
            dues = dues,
            expiries = runCatching { Expiries.list(reminders, now).map { GlanceBrain.Expiry(it.id, it.title, Expiries.daysLeft(it, now), it.memoryId.takeIf { id -> id > 0 }) } }.getOrDefault(emptyList()),
            alerts = runCatching { WeatherRepo.alerts(app, weather).map { GlanceBrain.Alert(it.key, it.title, it.text, it.severe, it.official) } }.getOrDefault(emptyList()),
            live = runCatching { LiveOrders.current(app, now) }.getOrDefault(emptyList()),
            parcels = loadParcels(app),
            tickets = tickets,
            trips = trips,
            sky = weather?.let { sky(it, now, zone) },
            spentToday = todays.sumOf { it.amount },
            spentMonth = expenses.filter { it.timestamp >= monthStart }.sumOf { it.amount },
            bigSpend = big?.let { GlanceBrain.BigSpend(it.merchant.take(24), it.amount) },
            birthdays = birthdays,
            onThisDay = onThisDay(app, today),
            penalty = penalty,
            snoozed = snoozed,
        )
    }

    /** Same subject, roughly: one title contains the other, or they share a long word. */
    fun sameThing(a: String, b: String): Boolean {
        val x = a.lowercase(Locale.ROOT).trim()
        val y = b.lowercase(Locale.ROOT).trim()
        if (x.isBlank() || y.isBlank()) return false
        if (x in y || y in x) return true
        val wx = Regex("""[a-z]{5,}""").findAll(x).map { it.value }.toSet()
        val wy = Regex("""[a-z]{5,}""").findAll(y).map { it.value }.toSet()
        return (wx intersect wy).isNotEmpty()
    }

    private val hourFmt = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)

    fun sky(w: Weather, now: Long, zone: ZoneId): GlanceBrain.Sky {
        val today = GlanceBrain.day(now, zone)
        val d = w.days.firstOrNull { it.date == today }
        val nowTime = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
        val rain = w.hours.firstOrNull { h ->
            h.time.toLocalDate() == today && h.time.isAfter(nowTime.plusMinutes(30)) && (h.rainChance ?: 0) >= 60 &&
                WeatherMath.sky(h.code).let { it == WeatherMath.Sky.RAIN || it == WeatherMath.Sky.HEAVY_RAIN || it == WeatherMath.Sky.DRIZZLE || it == WeatherMath.Sky.STORM }
        }
        return GlanceBrain.Sky(
            temp = w.now.temp, label = WeatherMath.label(w.now.code),
            sunrise = d?.sunrise?.atZone(zone)?.toInstant()?.toEpochMilli(),
            sunset = d?.sunset?.atZone(zone)?.toInstant()?.toEpochMilli(),
            clearish = WeatherMath.sky(w.now.code).let { it == WeatherMath.Sky.CLEAR || it == WeatherMath.Sky.PARTLY },
            rainAt = rain?.time?.format(hourFmt)?.lowercase(),
        )
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("glance", Context.MODE_PRIVATE)

    /** Photos from this day in earlier years: worked out once a day from the phone index. */
    private suspend fun onThisDay(app: MindSpaceApp, today: LocalDate): Pair<Int, Int>? {
        val p = prefs(app)
        if (p.getString("otd_date", null) != today.toString()) {
            val found = runCatching {
                val files = com.keepsakeai.app.phone.PhoneIndexDb.get(app).dao().all()
                com.keepsakeai.app.phone.PhoneAlbums.onThisDay(files, today).firstOrNull()
            }.getOrNull()
            p.edit().putString("otd_date", today.toString())
                .putInt("otd_years", found?.let { today.year - it.first } ?: 0)
                .putInt("otd_count", found?.second?.size ?: 0).apply()
        }
        val years = p.getInt("otd_years", 0)
        val count = p.getInt("otd_count", 0)
        return if (years > 0 && count > 0) years to count else null
    }

    // Parcels are found during the SMS read; the latest list is kept here for the widget.
    fun saveParcels(c: Context, list: List<Deliveries.Update>) {
        val arr = JSONArray()
        list.forEach { u ->
            arr.put(JSONObject().put("shop", u.shop).put("item", u.item ?: "").put("stage", u.stage.name).put("at", u.at).put("key", u.key).put("eta", u.eta?.toString() ?: ""))
        }
        prefs(c).edit().putString("parcels", arr.toString()).apply()
    }

    private fun loadParcels(c: Context): List<Deliveries.Update> = runCatching {
        val arr = JSONArray(prefs(c).getString("parcels", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Deliveries.Update(
                o.getString("shop"), o.optString("item").ifBlank { null }, Deliveries.Stage.valueOf(o.getString("stage")), o.getLong("at"),
                o.getString("key"), o.optString("eta").ifBlank { null }?.let { LocalDate.parse(it) }
            )
        }
    }.getOrDefault(emptyList())
}

/** What "not now" has taught the widget: cards hidden for a while, and kinds waved away often shown lower. */
object GlanceMemory {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("glance_learn", Context.MODE_PRIVATE)
    private const val FORTNIGHT = 14L * 24 * 60 * 60_000L

    fun notNow(c: Context, key: String, kind: GlanceBrain.Kind, now: Long = System.currentTimeMillis()) {
        val p = prefs(c)
        val hidden = JSONObject(p.getString("snooze", "{}") ?: "{}")
        hidden.put(key, now + 4 * 60 * 60_000L)
        val waves = JSONArray(p.getString("waves_${kind.name}", "[]") ?: "[]")
        val kept = JSONArray()
        (0 until waves.length()).map { waves.getLong(it) }.filter { now - it < FORTNIGHT }.forEach { kept.put(it) }
        if (kind != GlanceBrain.Kind.ALERT) kept.put(now)
        p.edit().putString("snooze", hidden.toString()).putString("waves_${kind.name}", kept.toString()).apply()
    }

    fun learned(c: Context, now: Long): Pair<Map<GlanceBrain.Kind, Int>, Set<String>> = runCatching {
        val p = prefs(c)
        val hidden = JSONObject(p.getString("snooze", "{}") ?: "{}")
        val live = hidden.keys().asSequence().filter { hidden.optLong(it) > now }.toSet()
        if (live.size != hidden.length()) {
            val tidy = JSONObject(); live.forEach { tidy.put(it, hidden.getLong(it)) }
            p.edit().putString("snooze", tidy.toString()).apply()
        }
        val penalty = GlanceBrain.Kind.entries.associateWith { k ->
            val waves = JSONArray(p.getString("waves_${k.name}", "[]") ?: "[]")
            GlanceBrain.penaltyFor((0 until waves.length()).count { now - waves.getLong(it) < FORTNIGHT })
        }.filterValues { it > 0 }
        penalty to live
    }.getOrDefault(emptyMap<GlanceBrain.Kind, Int>() to emptySet())
}
