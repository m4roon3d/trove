package com.keepsakeai.app.widget

import com.keepsakeai.app.capture.Deliveries
import com.keepsakeai.app.capture.LiveOrders
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The widget's brain, like Pixel's At a Glance: everything trove knows is turned into candidate cards, each scored
 * for how much it matters right now, and the top ones are shown. Pure (no Android), unit-tested.
 */
object GlanceBrain {

    enum class Kind { ALERT, EVENT, TRAVEL, LIVE, PARCEL, MONEY, TODO, EXPIRY, TRIP, MOMENT, GOLDEN, BIRTHDAY, MEMORY }

    /** What the button on a card does. */
    sealed interface Act {
        val label: String
        data class Link(override val label: String, val url: String) : Act
        data class Directions(val place: String, override val label: String = "directions") : Act
        data class Event(val id: Long, override val label: String = "open") : Act
        data class Tick(val todoId: Long, override val label: String = "done") : Act
        data class Dismiss(val reminderId: Long, override val label: String = "done") : Act
        data class App(val pkg: String, override val label: String = "open") : Act
        data class Tab(val tab: String, override val label: String = "open") : Act
        data class Memory(val id: Long, override val label: String = "open") : Act
    }

    data class Card(
        /** Stable for the same thing, so "not now" hides it. */
        val key: String,
        val kind: Kind,
        val icon: String,
        val title: String,
        val sub: String? = null,
        val score: Int,
        /** The button. */
        val act: Act? = null,
        /** Where tapping the card goes. */
        val open: Act? = null,
        /** A trove reminder behind this card: ✕ dismisses it for good instead of "not now". */
        val reminderId: Long? = null,
    )

    // ── What the brain is given ─────────────────────────────

    data class Event(
        val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean,
        val location: String = "", val link: String? = null,
        /** Set when this came from a trove reminder rather than the calendar. */
        val reminderId: Long? = null, val memoryId: Long? = null,
    )
    data class Task(val id: Long, val text: String, val due: Long?)
    data class Due(val id: Long, val title: String, val at: Long)
    data class Expiry(val id: Long, val title: String, val daysLeft: Int, val memoryId: Long?)
    data class Alert(val key: String, val title: String, val text: String, val severe: Boolean, val official: Boolean)
    data class Ticket(val id: Long, val carrier: String, val code: String, val at: Long, val memoryId: Long?)
    data class Trip(val id: Long, val place: String, val daysToGo: Long?, val day: Int?, val of: Int?, val packed: Int = 0, val toPack: Int = 0)
    data class Sky(
        val temp: Double?, val label: String?, val sunrise: Long?, val sunset: Long?,
        /** Clear or partly cloudy now: good light. */
        val clearish: Boolean,
        /** "4 pm" when rain looks likely later today. */
        val rainAt: String? = null,
    )
    data class Birthday(val name: String, val daysAway: Int, val memoryId: Long?)
    data class BigSpend(val merchant: String, val amount: Double)

    data class Input(
        val now: Long,
        val zone: ZoneId = ZoneId.systemDefault(),
        val currency: String = "INR",
        val events: List<Event> = emptyList(),
        /** The first timed thing tomorrow, for the evening look-ahead. */
        val tomorrowFirst: Event? = null,
        val tasks: List<Task> = emptyList(),
        val dues: List<Due> = emptyList(),
        val expiries: List<Expiry> = emptyList(),
        val alerts: List<Alert> = emptyList(),
        val live: List<LiveOrders.Update> = emptyList(),
        val parcels: List<Deliveries.Update> = emptyList(),
        val tickets: List<Ticket> = emptyList(),
        val trips: List<Trip> = emptyList(),
        val sky: Sky? = null,
        val spentToday: Double = 0.0,
        val spentMonth: Double = 0.0,
        val bigSpend: BigSpend? = null,
        val birthdays: List<Birthday> = emptyList(),
        /** Years ago (newest first) with camera photos taken on this day, and how many. */
        val onThisDay: Pair<Int, Int>? = null,
        // Learned from "not now".
        val penalty: Map<Kind, Int> = emptyMap(),
        val snoozed: Set<String> = emptySet(),
    )

    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN

    /** Every card worth showing now, most important first. */
    fun cards(i: Input): List<Card> {
        val out = mutableListOf<Card>()
        val today = day(i.now, i.zone)
        val hour = Instant.ofEpochMilli(i.now).atZone(i.zone).hour

        // Danger first: official warnings, storms, heavy rain. Never learned away.
        i.alerts.forEach { a ->
            out += Card(
                "alert:${a.key}", Kind.ALERT, if (a.official || a.severe) "⚠️" else "🌧️", a.title, a.text.take(90),
                score = when { a.official -> 100; a.severe -> 92; else -> 72 }, open = Act.Tab("home"),
            )
        }

        // Live orders and rides.
        i.live.filter { LiveOrders.live(it, i.now) }.forEach { u ->
            val done = u.stage == LiveOrders.Stage.DONE
            out += Card(
                "live:${u.pkg}:${u.at / (15 * MIN)}", Kind.LIVE, if (u.ride) "🚕" else "🛵", LiveOrders.headline(u, i.now),
                u.line.takeIf { it.isNotBlank() && !it.equals(LiveOrders.headline(u, i.now), true) },
                score = if (done) 40 else if (u.stage == LiveOrders.Stage.ARRIVED) 97 else if (u.ride) 94 else 93,
                act = Act.App(u.pkg), open = Act.App(u.pkg),
            )
        }

        // Travel bookings in the next day and a half.
        i.tickets.filter { it.at > i.now - HOUR && it.at - i.now < 36 * HOUR }.forEach { t ->
            val train = Regex("rail|irctc|train|express|mail", RegexOption.IGNORE_CASE).containsMatchIn(t.carrier)
            val soon = t.at - i.now < 3 * HOUR
            out += Card(
                "ticket:${t.id}", Kind.TRAVEL, if (train) "🚆" else "✈️",
                "${t.carrier} · ${whenLabel(t.at, i.now, i.zone)}", (if (train) "PNR " else "") + t.code,
                score = if (soon) 97 else 84, open = t.memoryId?.let { Act.Memory(it) } ?: Act.Tab("home"), reminderId = t.id,
            )
        }

        // Calendar and reminders: what's on now, and the next two things today.
        val timed = i.events.filter { !it.allDay && it.end > i.now && day(it.begin, i.zone) == today }.sortedBy { it.begin }
        timed.filter { it.begin <= i.now }.take(1).forEach { e ->
            out += Card(
                "event:${e.id}:${e.begin}", travelKind(e), eventIcon(e), e.title, "now · until ${time(e.end, i.zone)}" + place(e),
                score = 80, act = eventAct(e), open = eventOpen(e), reminderId = e.reminderId,
            )
        }
        timed.filter { it.begin > i.now }.take(2).forEachIndexed { n, e ->
            val mins = ((e.begin - i.now) / MIN).toInt()
            val score = when {
                mins <= 15 -> 96
                mins <= 60 -> 86
                else -> (66 - (mins / 60) * 2).coerceAtLeast(50)
            } - n * 6
            val sub = (if (mins <= 60) "in $mins min · ${time(e.begin, i.zone)}" else "at ${time(e.begin, i.zone)}") + place(e)
            out += Card("event:${e.id}:${e.begin}", travelKind(e), eventIcon(e), e.title, sub, score, eventAct(e), eventOpen(e), e.reminderId)
        }
        i.events.filter { it.allDay && day(it.begin, i.zone) == today }.take(1).forEach { e ->
            out += Card("event:${e.id}:${e.begin}", travelKind(e), eventIcon(e), e.title, "today", 38, open = eventOpen(e), reminderId = e.reminderId)
        }

        // Bills and payments due.
        i.dues.forEach { d ->
            val days = daysBetween(today, day(d.at, i.zone))
            if (days > 5) return@forEach
            val (score, sub) = when {
                days < 0 -> 90 to "overdue by ${-days} day${if (days < -1) "s" else ""}"
                days == 0 -> 88 to "due today"
                days == 1 -> 80 to "due tomorrow"
                days == 2 -> 72 to "due in 2 days"
                else -> 52 to "due in $days days"
            }
            out += Card("due:${d.id}", Kind.MONEY, "💳", d.title, sub, score, Act.Dismiss(d.id, "paid"), Act.Tab("home"), d.id)
        }
        i.bigSpend?.let { b ->
            out += Card("big:${b.merchant}:$today", Kind.MONEY, "💸", "${money(i.currency, b.amount)} at ${b.merchant}", "bigger than your usual spend", 44, open = Act.Tab("spend"))
        }

        // To-dos: what's late, then what's due today.
        val open = i.tasks.filter { it.due != null }
        val late = open.filter { it.due!! < startOfDay(i.now, i.zone) }.sortedBy { it.due }
        val dueToday = open.filter { day(it.due!!, i.zone) == today }.sortedBy { it.due }
        late.firstOrNull()?.let { t ->
            out += Card("todo:${t.id}", Kind.TODO, "⏰", t.text, if (late.size > 1) "+${late.size - 1} more overdue" else "overdue", 70, Act.Tick(t.id), Act.Tab("home"))
        }
        dueToday.filter { it.due!! > i.now - 3 * HOUR }.take(2).forEachIndexed { n, t ->
            val left = dueToday.size
            out += Card(
                "todo:${t.id}", Kind.TODO, "✅", t.text,
                if (n == 0 && left > 1) "$left things left today" else "today",
                62 - n * 4, Act.Tick(t.id), Act.Tab("home"),
            )
        }

        // Documents running out.
        i.expiries.filter { it.daysLeft in 0..7 }.forEach { x ->
            out += Card(
                "expiry:${x.id}", Kind.EXPIRY, "📄", x.title, if (x.daysLeft == 0) "expires today" else "expires in ${x.daysLeft} day${if (x.daysLeft > 1) "s" else ""}",
                if (x.daysLeft <= 2) 66 else 56, open = x.memoryId?.let { Act.Memory(it) } ?: Act.Tab("home"), reminderId = x.id,
            )
        }

        // Parcels.
        i.parcels.forEach { p ->
            val eta = p.eta?.let { daysBetween(today, it) }
            val delivered = p.stage == Deliveries.Stage.DELIVERED
            if (delivered && i.now - p.at > 6 * HOUR) return@forEach
            val (score, title) = when {
                delivered -> 30 to "${p.shop} parcel delivered"
                p.stage == Deliveries.Stage.OUT_FOR_DELIVERY -> 76 to "${p.shop} parcel out for delivery"
                eta == 0 -> 64 to "${p.shop} parcel arriving today"
                eta == 1 -> 38 to "${p.shop} parcel arriving tomorrow"
                else -> return@forEach
            }
            out += Card("parcel:${p.key}", Kind.PARCEL, "📦", title, p.item, score, open = Act.Tab("home"))
        }

        // Trips.
        i.trips.forEach { t ->
            when {
                t.day != null && t.of != null -> out += Card(
                    "trip:${t.id}:$today", Kind.TRIP, "🧳", "Day ${t.day} of ${t.of} · ${t.place}", null, 68, open = Act.Memory(t.id),
                )
                t.daysToGo != null && t.daysToGo in 1..7 -> out += Card(
                    "trip:${t.id}:$today", Kind.TRIP, "🧳",
                    t.place + if (t.daysToGo == 1L) " tomorrow" else " in ${t.daysToGo} days",
                    when {
                        t.toPack > 0 && t.packed >= t.toPack -> "all packed"
                        t.toPack > 0 -> "${t.packed} of ${t.toPack} packed"
                        else -> "packing list ready"
                    },
                    (72 - t.daysToGo.toInt() * 2), open = Act.Memory(t.id),
                )
            }
        }

        // People.
        i.birthdays.filter { it.daysAway in 0..3 }.forEach { b ->
            out += Card(
                "bday:${b.name}:${today.year}", Kind.BIRTHDAY, "🎂",
                "${b.name}'s birthday " + when (b.daysAway) { 0 -> "today"; 1 -> "tomorrow"; else -> "in ${b.daysAway} days" },
                null, when (b.daysAway) { 0 -> 82; 1 -> 62; else -> 46 }, open = b.memoryId?.let { Act.Memory(it) } ?: Act.Tab("home"),
            )
        }

        // Light for photos: the hour before sunset and just after sunrise, when the sky is clear enough.
        i.sky?.takeIf { it.clearish }?.let { s ->
            s.sunset?.let { set ->
                if (i.now in (set - 75 * MIN) until set) out += Card(
                    "golden:pm:$today", Kind.GOLDEN, "🌇", "Golden light until ${time(set, i.zone)}", "good time for photos", 52, open = Act.Tab("camera"),
                )
            }
            s.sunrise?.let { rise ->
                if (i.now in rise until (rise + 45 * MIN)) out += Card(
                    "golden:am:$today", Kind.GOLDEN, "🌄", "Soft morning light until ${time(rise + 45 * MIN, i.zone)}", "good time for photos", 48, open = Act.Tab("camera"),
                )
            }
        }

        // A year ago today.
        i.onThisDay?.let { (years, count) ->
            if (hour in 8..21) out += Card(
                "otd:$today", Kind.MEMORY, "📸", if (years == 1) "A year ago today" else "$years years ago today",
                "$count photo${if (count > 1) "s" else ""} from this day", 34, open = Act.Tab("home"),
            )
        }

        // The moment of the day.
        when (hour) {
            in 5..9 -> {
                val first = timed.firstOrNull { it.begin > i.now }
                val things = timed.count { it.begin > i.now } + dueToday.size
                val bits = listOfNotNull(
                    first?.let { "first: ${it.title} at ${time(it.begin, i.zone)}" },
                    i.sky?.rainAt?.let { "rain likely around $it, take an umbrella" },
                )
                out += Card(
                    "moment:morning:$today", Kind.MOMENT, "☀️",
                    "Good morning" + if (things > 0) " · $things thing${if (things > 1) "s" else ""} today" else " · a clear day",
                    bits.joinToString(" · ").ifBlank { null }, 54, open = Act.Tab("home"),
                )
            }
            in 18..20 -> if (i.spentToday > 0) out += Card(
                "moment:evening:$today", Kind.MOMENT, "💸", "Spent ${money(i.currency, i.spentToday)} today",
                "${money(i.currency, i.spentMonth)} this month", 42, open = Act.Tab("spend"),
            )
        }
        if (hour >= 20) i.tomorrowFirst?.let { e ->
            out += Card(
                "moment:tomorrow:$today", Kind.MOMENT, "🌙",
                "Tomorrow: ${e.title}", if (e.allDay) "all day" else "at ${time(e.begin, i.zone)}" + place(e), 50, open = eventOpen(e),
            )
        }

        return out
            .filter { it.key !in i.snoozed }
            .distinctBy { it.key }
            .map { c -> if (c.kind == Kind.ALERT) c else c.copy(score = c.score - (i.penalty[c.kind] ?: 0)) }
            .sortedByDescending { it.score }
    }

    /** When the cards will next change on their own, so the widget redraws then (never sooner than a minute). */
    fun nextChange(i: Input): Long? {
        val times = mutableListOf<Long>()
        i.events.forEach { e -> listOf(e.begin - 60 * MIN, e.begin - 15 * MIN, e.begin, e.end).forEach(times::add) }
        // Count down by the minute in the quarter-hour before something starts.
        i.events.firstOrNull { !it.allDay && it.begin > i.now && it.begin - i.now <= 15 * MIN }?.let { times += i.now + MIN }
        i.live.firstOrNull { LiveOrders.live(it, i.now) && it.minutes != null }?.let { times += i.now + 2 * MIN }
        i.tickets.forEach { times += it.at - 3 * HOUR; times += it.at + HOUR }
        i.sky?.sunset?.let { times += it - 75 * MIN; times += it }
        i.sky?.sunrise?.let { times += it; times += it + 45 * MIN }
        val start = startOfDay(i.now, i.zone)
        listOf(5, 10, 18, 20, 21, 24).forEach { h -> times += start + h * HOUR }
        return times.filter { it > i.now + 30_000L }.minOrNull()?.coerceAtLeast(i.now + MIN)
    }

    // ── Learning from "not now" ─────────────────────────────

    /** How far to push a kind down after being waved away [recent] times in the last fortnight. */
    fun penaltyFor(recent: Int): Int = (recent * 6).coerceAtMost(30)

    // ── Helpers ─────────────────────────────

    private fun eventAct(e: Event): Act? = when {
        e.link != null -> Act.Link(if ("meet.google" in e.link || "zoom" in e.link || "teams" in e.link || "webex" in e.link) "join" else "open", e.link)
        e.location.isNotBlank() && !e.location.startsWith("http") -> Act.Directions(e.location)
        else -> null
    }

    private fun eventOpen(e: Event): Act = when {
        e.reminderId != null -> e.memoryId?.takeIf { it > 0 }?.let { Act.Memory(it) } ?: Act.Tab("home")
        else -> Act.Event(e.id)
    }

    private val travelWords = Regex("""\b(flight|train|bus|boarding|departure|pnr|airport|✈)""", RegexOption.IGNORE_CASE)
    private fun travelKind(e: Event) = if (travelWords.containsMatchIn(e.title)) Kind.TRAVEL else Kind.EVENT
    private fun eventIcon(e: Event): String = when {
        Regex("""\b(train|rail)""", RegexOption.IGNORE_CASE).containsMatchIn(e.title) -> "🚆"
        travelWords.containsMatchIn(e.title) -> "✈️"
        Regex("""birthday|bday""", RegexOption.IGNORE_CASE).containsMatchIn(e.title) -> "🎂"
        Regex("""doctor|dentist|clinic|hospital|appointment""", RegexOption.IGNORE_CASE).containsMatchIn(e.title) -> "🩺"
        e.link != null -> "📹"
        else -> "🗓️"
    }

    private fun place(e: Event) = if (e.location.isNotBlank() && !e.location.startsWith("http")) " · " + e.location.substringBefore(",").take(28) else ""

    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    fun time(ms: Long, zone: ZoneId): String = Instant.ofEpochMilli(ms).atZone(zone).format(timeFmt).lowercase().replace(":00 ", " ")

    private fun whenLabel(at: Long, now: Long, zone: ZoneId): String {
        val d = daysBetween(day(now, zone), day(at, zone))
        return (if (d == 0) "today " else if (d == 1) "tomorrow " else "") + time(at, zone)
    }

    fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun startOfDay(ms: Long, zone: ZoneId): Long = day(ms, zone).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun daysBetween(a: LocalDate, b: LocalDate): Int = (b.toEpochDay() - a.toEpochDay()).toInt()

    private fun money(currency: String, v: Double): String {
        val n = NumberFormat.getIntegerInstance(Locale("en", "IN")).format(v.roundToInt())
        return if (currency.equals("INR", true)) "₹$n" else "$currency $n"
    }
}
