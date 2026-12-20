package com.keepsakeai.app.agent

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.preferences.EntityStore
import com.keepsakeai.app.data.preferences.TodoStore
import com.keepsakeai.app.notify.Notifier
import com.keepsakeai.app.people.PeopleNudges
import com.keepsakeai.app.travel.Trips
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Runs the background agents twice a day, and on events (a share saying "compare", an SMS import). */
object AgentWork {
    private const val PERIODIC = "agents_periodic"
    private const val NOW = "agents_now"
    private const val DAY = 86_400_000L
    private val lock = Mutex()

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AgentWorker>(12, TimeUnit.HOURS).setConstraints(constraints).build()
        )
    }

    fun runNow(context: Context, only: AgentId? = null) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW + (only?.name ?: ""), ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AgentWorker>().setConstraints(constraints)
                .setInputData(workDataOf("only" to (only?.name ?: ""))).build()
        )
    }

    /** Adds findings to the inbox; runs the safe ones straight away when that agent is trusted. Returns how many are new. */
    suspend fun propose(app: MindSpaceApp, list: List<AgentAction>): Int {
        val inbox = AgentInbox(app)
        var n = 0
        list.forEach { a ->
            val added = inbox.propose(a) ?: return@forEach
            n++
            if (a.tool in AgentTools.SAFE && inbox.autoApprove(a.agent)) runCatching {
                val undo = AgentTools.apply(app, added)
                inbox.update(added.id) { it.copy(status = AgentAction.DONE, undo = undo) }
            }
        }
        return n
    }

    private val TRIP_STAYS_RULE =
        "Add a **Where to stay** section: each stay on its own bullet as [[stay: Name, Town | check-in | nights]] (dates as " +
            "YYYY-MM-DD from the trip, nights as a number) followed by the area, rating and price per night in INR, then " +
            "[[stays: Town | check-in | nights]] on its own line. Never write booking URLs yourself."

    private fun enough(app: MindSpaceApp, calls: Int) = AgentRunner.budgetLeft(app) >= calls

    suspend fun runAll(app: MindSpaceApp, only: AgentId? = null) = lock.withLock {
        val inbox = AgentInbox(app)
        val before = inbox.pending().size
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        fun on(a: AgentId) = (only == null || only == a) && inbox.enabled(a)
        val memories = runCatching { app.database.dao().getRecentMemories(400) }.getOrDefault(emptyList())

        // Money watchdog: rules only, no AI needed.
        if (on(AgentId.MONEY)) runCatching {
            val expenses = app.database.dao().observeAllExpenses().first()
            propose(app, Watchers.money(expenses, now, zone) + Watchers.receipts(memories, now, zone))
        }

        // Tidy-up: rules daily, and a written review of the week on Sunday evening.
        if (on(AgentId.TIDY)) runCatching {
            if (now - inbox.lastRun("tidy_rules") > 20 * 60 * 60_000L) {
                propose(app, Watchers.tidy(memories, TodoStore(app).all(), now, zone))
                inbox.markRun("tidy_rules")
            }
            val sundayEvening = today.dayOfWeek == DayOfWeek.SUNDAY && java.time.LocalTime.now(zone).hour >= 17 || today.dayOfWeek == DayOfWeek.MONDAY
            val week = today.minusDays(if (today.dayOfWeek == DayOfWeek.MONDAY) 1 else 0).let { "${it.year}-${it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}" }
            if (sundayEvening && enough(app, 6) && inbox.firstTime("review:$week")) {
                AgentRunner.run(
                    app, AgentId.TIDY,
                    "Write the user's review of this past week: what they saved (search_saved for this week's things), what's coming up next week (upcoming), " +
                        "money (spending for 7 days) and open to-dos. Keep it short, warm and useful, with 3 things to focus on next week. " +
                        "Save it with save_note titled \"Your week, ${today.minusDays(6).format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))}–${today.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))}\" in collection Reviews.",
                    maxSteps = 6, keyPrefix = "review:$week",
                )
            }
        }

        // Trip agent: once per trip, up to 10 days before it starts.
        if (on(AgentId.TRIP)) runCatching {
            memories.filter { runCatching { Trips.isTrip(it) }.getOrDefault(false) }.forEach { m ->
                val t = Trips.tripFor(app, m) ?: return@forEach
                val s = Trips.status(t, today)
                // "tripv2": trips already planned once get one more plan with live stays and opening days.
                if (s is Trips.Status.Ahead && s.daysToGo in 1..10 && enough(app, 10) && inbox.firstTime("tripv2:${m.id}")) {
                    run {
                        AgentRunner.run(
                            app, AgentId.TRIP,
                            "The user has a trip to ${t.destination}" + (t.start?.let { " from $it" } ?: "") + (t.end?.let { " to $it" } ?: "") +
                                " (trip card #${m.id}). Get ready for it: read the card, find their bookings and saved places there (search_saved), " +
                                "check the weather for ${t.destination}, and look at what's already on (upcoming). Then save ONE card \"${t.destination} trip plan\" " +
                                "with a day-by-day plan using their saved places, a packing list for the weather, and key times. Propose reminders for " +
                                "web check-in (48 hours before flights), hotel check-in and anything to book or buy, and calendar events for fixed bookings. " +
                                "Use maps_search to check each day's places are open on that weekday (swap any that are closed and say so), and unless " +
                                "a stay is already booked, find 3-5 well-rated stays near where the days are spent. " + TRIP_STAYS_RULE +
                                " Keep the \"Places from Google Maps\" line from maps_search at the end of the note.",
                            maxSteps = 10,
                            keyPrefix = "trip:${m.id}",
                        )
                    }
                }
            }
        }

        // Gift concierge: three weeks before birthdays, three specific gifts with prices and links.
        if (on(AgentId.PEOPLE)) runCatching {
            PeopleNudges.birthdays(EntityStore(app).all(), now, 21).filter { it.daysAway in 1..21 }.forEach { b ->
                val name = b.entity.name
                val first = name.split(" ").first()
                val day = today.plusDays(b.daysAway.toLong())
                val by = day.minusDays(if (b.daysAway > 7) 3 else 1)
                if (enough(app, 8) && inbox.firstTime("bday:${name.lowercase(Locale.ROOT)}:${today.year}")) {
                    AgentRunner.run(
                        app, AgentId.PEOPLE,
                        "$name's birthday is on ${day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))} " +
                            "(in ${b.daysAway} day${if (b.daysAway > 1) "s" else ""}). Be their gift concierge. First read person(\"$name\") and " +
                            "search_saved for what the user saved about them and for gifts given to them before (don't repeat a past gift). Then pick 3 " +
                            "thoughtful, specific gifts that fit them at different prices. For each, use web_search to find a real product page " +
                            "in India (Amazon.in, Flipkart, Nykaa, the brand's own store or similar) with today's price. Propose gift_idea for each " +
                            "(person \"$name\", by ${by}). Then save ONE card with save_note titled \"Gifts for $first\" in collection People: " +
                            "each idea with why it fits, price and link. If you know too little about them, say so in the card and suggest 3 safe " +
                            "ideas anyway.",
                        maxSteps = 9, keyPrefix = "bday:$name:${today.year}",
                    )
                }
            }
        }

        // Follow-ups: promises in what you wrote or shared lately.
        if (on(AgentId.FOLLOWUP)) runCatching {
            val since = inbox.lastRun("followup").takeIf { it > 0 } ?: (now - 2 * DAY)
            if (now - inbox.lastRun("followup") > 20 * 60 * 60_000L) {
                val mine = memories.filter {
                    it.createdAt > since && it.source in setOf(CaptureSource.TEXT_NOTE, CaptureSource.VOICE_MEMO, CaptureSource.SHARE_SHEET, CaptureSource.SCREENSHOT_OCR, CaptureSource.LINK_CAPTURE)
                }.take(15)
                if (mine.isNotEmpty() && enough(app, 4)) {
                    AgentRunner.run(
                        app, AgentId.FOLLOWUP,
                        "Look through what the user wrote or saved lately (below) for promises and loose ends: things they said they'd do, " +
                            "people to call or reply to, things to book, buy or send. Check list_todos and upcoming first so you don't repeat what's there. " +
                            "For each real one, propose add_todo (with a due date if one was said) or add_reminder for a set time. If there are none, propose nothing.",
                        background = mine.joinToString("\n\n") { "#${it.id} ${it.title} (${SimpleDateFormat("d MMM", Locale.ENGLISH).format(Date(it.createdAt))}): ${it.rawContent.take(500)}" },
                        maxSteps = 4, keyPrefix = "followup",
                    )
                }
                inbox.markRun("followup")
            }
        }

        // Look-out: once a week, one web-searched call for release dates, price drops and subscription prices.
        if (on(AgentId.LOOKOUT)) runCatching { LookOut.run(app, force = only == AgentId.LOOKOUT) }

        // Weekend planner: Friday afternoon/evening (or Saturday morning if missed), once a week.
        if (on(AgentId.WEEKEND)) runCatching {
            val hour = java.time.LocalTime.now(zone).hour
            val window = (today.dayOfWeek == DayOfWeek.FRIDAY && hour >= 15) || (today.dayOfWeek == DayOfWeek.SATURDAY && hour < 11)
            val sat = if (today.dayOfWeek == DayOfWeek.FRIDAY) today.plusDays(1) else today
            val wk = "${sat.get(IsoFields.WEEK_BASED_YEAR)}w${sat.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"
            if ((window || only == AgentId.WEEKEND) && enough(app, 9) && inbox.firstTime("weekend:$wk")) {
                val fmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
                val sun = sat.plusDays(1)
                AgentRunner.run(
                    app, AgentId.WEEKEND,
                    "Plan the user's weekend, ${sat.format(fmt)} and ${sun.format(fmt)}, near where they are. Read their open_list (things they want " +
                        "to do, and their food & drink taste), the weather for both days, and upcoming for anything already fixed. Pick 3 to 5 things " +
                        "across the two days from their own list, with a meal out that fits their taste; use maps_search to check each place is open " +
                        "that day and roughly where it is, and keep each day in one part of town. If rain is likely, favour indoor things. Say who " +
                        "to go with when the list names someone. Save ONE card titled \"Your weekend, ${sat.format(java.time.format.DateTimeFormatter.ofPattern("d", Locale.ENGLISH))}–" +
                        "${sun.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))}\" in collection Plans: a short plan per day with times, " +
                        "why each pick, and one backup idea. Keep the \"Places from Google Maps\" line. Don't add reminders or calendar events.",
                    maxSteps = 9, keyPrefix = "weekend:$wk",
                )
            }
        }

        // Concerts near you: weekly, three months ahead, matched to saved music.
        if (on(AgentId.CONCERTS)) runCatching { Concerts.run(app, force = only == AgentId.CONCERTS) }

        // Monthly recap: in the first days of a month, once.
        if (on(AgentId.RECAP)) runCatching { MonthlyRecap.run(app, force = only == AgentId.RECAP) }

        // Keep in touch: at most one person a week, from outings you tagged. Rules only.
        if (on(AgentId.KEEP)) runCatching {
            val wk = "${today.get(IsoFields.WEEK_BASED_YEAR)}w${today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"
            val prefs = app.getSharedPreferences("keep_in_touch", Context.MODE_PRIVATE)
            if (only == AgentId.KEEP || prefs.getString("week", "") != wk) {
                val people = com.keepsakeai.app.data.preferences.EntityStore(app).all()
                val nudged = prefs.all.filterKeys { it.startsWith("p:") }.mapNotNull { (k, v) -> (v as? Long)?.let { k.drop(2) to it } }.toMap()
                val n = com.keepsakeai.app.people.KeepInTouch.due(people, app.database.dao().getRecentMemories(3000), now, nudged, zone)
                if (n != null) {
                    val e = n.person
                    val phone = e.phone?.takeIf { e.linked && it.isNotBlank() }
                    val action = if (phone != null) AgentAction(
                        0, AgentId.KEEP, com.keepsakeai.app.people.KeepInTouch.title(n), "You usually see each other every ${n.usualGapDays / 7} weeks or so.",
                        tool = "reach", args = org.json.JSONObject().put("name", e.name).put("phone", phone).toString(), key = "keep:${e.key}:$wk",
                    ) else AgentAction(
                        0, AgentId.KEEP, com.keepsakeai.app.people.KeepInTouch.title(n), "You usually see each other every ${n.usualGapDays / 7} weeks or so.",
                        tool = "add_todo", args = org.json.JSONObject().put("text", "Catch up with ${e.name.split(" ").first()}").toString(), key = "keep:${e.key}:$wk",
                    )
                    if (propose(app, listOf(action)) > 0) prefs.edit().putLong("p:${e.key}", now).apply()
                }
                prefs.edit().putString("week", wk).apply()
            }
        }

        // Your year: from 26 Dec to 7 Jan, once.
        if (on(AgentId.YEAR)) runCatching { YearWrap.run(app, force = only == AgentId.YEAR) }

        // Paperwork scout: weekly, documents on the phone with an end date → expiries. Rules only; text stays on the phone.
        if (on(AgentId.PAPERS)) runCatching {
            if (only == AgentId.PAPERS || now - inbox.lastRun("papers") > 6 * DAY) {
                val files = com.keepsakeai.app.phone.PhoneIndexDb.get(app).dao().all()
                val finds = com.keepsakeai.app.phone.PaperworkScout.finds(files, com.keepsakeai.app.data.preferences.ReminderStore(app).all(), now)
                val fmt = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH)
                propose(app, finds.map { f ->
                    AgentAction(
                        0, AgentId.PAPERS, "🗂️ ${f.title} ends ${fmt.format(Date(f.endsAt))}", "Found on your phone. Keep it as an expiry so trove reminds you in time?",
                        tool = "add_expiry", args = org.json.JSONObject().put("title", f.title).put("at", f.endsAt).put("uri", f.uri).toString(),
                        key = "papers:${f.title.lowercase(Locale.ROOT)}:${f.endsAt / DAY}",
                    )
                })
                inbox.markRun("papers")
            }
        }

        // Renewals helper: how to renew things that are about to end, started in good time.
        if (on(AgentId.RENEW)) runCatching { Renewals.run(app) { enough(app, it) } }

        // Split & settle: outings with people where you paid. Rules only, no AI.
        if (on(AgentId.SPLIT)) runCatching { SplitSettle.run(app) }

        // Outing journal: photos from one place within a few hours → a journal card to approve.
        if (on(AgentId.JOURNAL)) runCatching { OutingJournal.run(app) }

        // Shortlist comparer: when you've saved several places lately, or shared one saying "compare".
        if (on(AgentId.COMPARE)) runCatching {
            val places = memories.filter {
                now - it.createdAt < 14 * DAY && !it.sourceUrl.isNullOrBlank() &&
                    com.keepsakeai.app.capture.PlaceMedia.looksLikePlace(it.sourceUrl, "${it.title} ${it.aiSummary}")
            }
            val asked = memories.any { now - it.createdAt < 2 * DAY && Regex("""\bcompare\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.rawContent) }
            val sig = places.map { it.id }.sorted().joinToString(",")
            val prefs = app.getSharedPreferences("agents", Context.MODE_PRIVATE)
            if ((places.size >= 3 || (asked && places.size >= 2)) && sig != prefs.getString("compare_sig", "") && enough(app, 8)) {
                prefs.edit().putString("compare_sig", sig).apply()
                AgentRunner.run(
                    app, AgentId.COMPARE,
                    "The user saved these places lately. Group the ones that are alternatives for the same need (same town or area and the same kind: " +
                        "stays, flats, restaurants…). For each group of 2 or more, read them (get_card, and read_page for details) and save ONE comparison card " +
                        "per group with save_note: for each option the price, rating, location, highlights and catches, then your pick and why. " +
                        "Use any notes the user wrote. If none of them are alternatives to each other, propose nothing.",
                    background = places.joinToString("\n") { "#${it.id} ${it.title} <${it.sourceUrl}> — ${it.aiSummary.take(160)}" },
                    keyPrefix = "compare:$sig",
                )
            }
        }

        val fresh = inbox.pending().size - before
        if (fresh > 0) {
            Notifier.show(
                app, Notifier.AGENTS, 7601,
                if (fresh == 1) "trove has a suggestion" else "trove has $fresh suggestions",
                inbox.pending().take(3).joinToString(" · ") { it.title.take(60) },
                openTab = "agents",
            )
        }
    }
}

class AgentWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val only = inputData.getString("only")?.takeIf { it.isNotBlank() }?.let { runCatching { AgentId.valueOf(it) }.getOrNull() }
        runCatching { AgentWork.runAll(applicationContext as MindSpaceApp, only) }
        return Result.success()
    }
}
