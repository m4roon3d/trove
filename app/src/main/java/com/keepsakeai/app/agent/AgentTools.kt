package com.keepsakeai.app.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.data.preferences.EntityStore
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.app.data.preferences.TodoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * What agents can do. Reading tools run straight away; changing tools become [AgentAction]s that wait for approve
 * (or run on their own when the agent is trusted and the action is safe). Everything an action does can be undone.
 */
object AgentTools {

    /** Actions that only add or tidy trove's own things, so they may run without asking when allowed. */
    val SAFE = setOf("add_todo", "add_reminder", "save_note", "rename_card", "close_todo", "split_bill", "concert_interested", "gift_idea", "add_expiry")

    /** Actions that need you there: they open another app. */
    val NEEDS_SCREEN = setOf("add_calendar_event", "open_link", "reach")

    private fun fn(name: String, description: String, props: Map<String, Pair<String, String>>, required: List<String> = emptyList()): JSONObject {
        val p = JSONObject()
        props.forEach { (k, v) -> p.put(k, JSONObject().put("type", v.first).put("description", v.second)) }
        val o = JSONObject().put("name", name).put("description", description)
        // Gemini rejects an object schema with no properties, so tools without inputs have no parameters at all.
        if (props.isNotEmpty()) o.put("parameters", JSONObject().put("type", "object").put("properties", p).apply { if (required.isNotEmpty()) put("required", JSONArray(required)) })
        return o
    }

    /** Gemini function declarations. */
    fun declarations(): JSONArray = JSONArray(
        listOf(
            fn("search_saved", "Search the user's saved cards (notes, links, places, receipts, tickets) by meaning. Returns ids, titles and summaries.",
                mapOf("query" to ("string" to "what to look for"), "limit" to ("integer" to "how many, default 8")), listOf("query")),
            fn("get_card", "Read one saved card in full by id.", mapOf("id" to ("integer" to "card id")), listOf("id")),
            fn("list_todos", "The user's open to-dos with due dates.", emptyMap()),
            fn("upcoming", "Calendar events and trove reminders for the next days.", mapOf("days" to ("integer" to "how many days ahead, default 7"))),
            fn("spending", "The user's spending: totals and the biggest merchants, optionally for one merchant.",
                mapOf("days" to ("integer" to "how many days back, default 30"), "merchant" to ("string" to "optional merchant name"))),
            fn("weather", "Weather forecast, for the user's location or a named place.", mapOf("place" to ("string" to "optional place name"))),
            fn("read_page", "Read a web page (a listing, article or booking page) as text.", mapOf("url" to ("string" to "the link")), listOf("url")),
            fn("web_search", "Search the web for live facts: prices, opening hours, distances, reviews, how to cancel something.",
                mapOf("query" to ("string" to "the question")), listOf("query")),
            fn("maps_search", "Google Maps lookup for real places: stays, restaurants, sights and shops in or near a place, with rating, price, " +
                "opening hours and closed days. Name the town, e.g. \"3 well-rated mid-range stays near Yercaud lake\" or \"is Lady's Seat open on Monday\".",
                mapOf("query" to ("string" to "what to find, with the town"),
                    "near_me" to ("boolean" to "true to search around the phone's current position, for places nearby")), listOf("query")),
            fn("open_list", "Things the user wants to do some day: films and shows to watch, places to try, books, music, dishes to cook, events, people to meet. " +
                "Also their food & drink taste.", emptyMap()),
            fn("person", "What the user has saved about a person: notes and related cards.", mapOf("name" to ("string" to "their name")), listOf("name")),
            // Changing tools: these wait for the user.
            fn("add_todo", "Propose a to-do.", mapOf("text" to ("string" to "the to-do"), "due" to ("string" to "optional due date yyyy-MM-dd"), "why" to ("string" to "one short reason")), listOf("text")),
            fn("add_reminder", "Propose a reminder at a date and time.",
                mapOf("title" to ("string" to "what"), "when" to ("string" to "yyyy-MM-dd HH:mm"), "why" to ("string" to "one short reason")), listOf("title", "when")),
            fn("add_calendar_event", "Propose a calendar event.",
                mapOf("title" to ("string" to "event"), "start" to ("string" to "yyyy-MM-dd HH:mm"), "end" to ("string" to "optional yyyy-MM-dd HH:mm"),
                    "location" to ("string" to "optional"), "notes" to ("string" to "optional")), listOf("title", "start")),
            fn("save_note", "Propose saving a note card (a plan, itinerary, comparison, checklist, gift ideas). Markdown allowed.",
                mapOf("title" to ("string" to "card title"), "text" to ("string" to "the content"), "collection" to ("string" to "optional, e.g. Travel, Plans, People")),
                listOf("title", "text")),
            fn("gift_idea", "Propose keeping one gift idea for a person on their list. trove then watches its price and reminds them before the day.",
                mapOf("person" to ("string" to "who it's for"), "idea" to ("string" to "the gift, specific (brand and model if any)"),
                    "price" to ("number" to "rough price in ₹"), "url" to ("string" to "a real product page from web_search"),
                    "why" to ("string" to "why it fits them, in a sentence"), "by" to ("string" to "get it by, yyyy-MM-dd")),
                listOf("person", "idea", "why")),
            fn("rename_card", "Propose a clearer title for a saved card.", mapOf("id" to ("integer" to "card id"), "title" to ("string" to "new title")), listOf("id", "title")),
            fn("close_todo", "Propose marking a to-do done.", mapOf("id" to ("integer" to "to-do id"), "why" to ("string" to "short reason")), listOf("id")),
            fn("open_link", "Propose opening a link for the user, e.g. a page to cancel a subscription.",
                mapOf("url" to ("string" to "the link"), "label" to ("string" to "what it is")), listOf("url", "label")),
        )
    )

    fun isAction(name: String) = name in SAFE || name in NEEDS_SCREEN

    // ── Reading tools ─────────────────────────────

    private val day = SimpleDateFormat("EEE d MMM yyyy", Locale.ENGLISH)
    private val dayTime = SimpleDateFormat("EEE d MMM, h:mm a", Locale.ENGLISH)

    suspend fun read(app: MindSpaceApp, name: String, a: JSONObject): String = withContext(Dispatchers.IO) {
        runCatching {
            when (name) {
                "search_saved" -> {
                    val all = app.database.dao().getRecentMemories(1500)
                    val q = a.optString("query")
                    val ranked = app.vectorSearch.rankMemories(q, all, topK = a.optInt("limit", 8).coerceIn(1, 15)).map { it.memory }
                    val words = q.lowercase(Locale.ROOT).split(Regex("\\W+")).filter { it.length > 3 }
                    val literal = all.filter { m -> words.any { w -> "${m.title} ${m.aiSummary}".lowercase(Locale.ROOT).contains(w) } }.take(6)
                    (literal + ranked).distinctBy { it.id }.take(12).joinToString("\n") { cardLine(it) }.ifBlank { "Nothing saved matches." }
                }
                "get_card" -> app.database.dao().getMemoryById(a.optLong("id"))?.let { m ->
                    "${cardLine(m)}\nLink: ${m.sourceUrl ?: "none"}\nTags: ${m.tagsCsv}\nSaved: ${day.format(Date(m.createdAt))}\n" +
                        "Photos: ${m.photoUrisCsv.split(",").count { it.isNotBlank() }}\nContent:\n${m.rawContent.take(3000)}"
                } ?: "No card with that id."
                "list_todos" -> TodoStore(app).all().filter { !it.done }.take(40).joinToString("\n") { t ->
                    "#${t.id} ${t.text}" + (t.due?.let { " (due ${day.format(Date(it))})" } ?: "")
                }.ifBlank { "No open to-dos." }
                "upcoming" -> {
                    val days = a.optInt("days", 7).coerceIn(1, 60)
                    val now = System.currentTimeMillis()
                    val end = now + days * 86_400_000L
                    val cal = runCatching { com.keepsakeai.app.calendar.CalendarReader.events(app, now, end) }.getOrDefault(emptyList())
                        .map { "${dayTime.format(Date(it.begin))}: ${it.title}" + (if (it.location.isNotBlank()) " @ ${it.location}" else "") }
                    val rem = ReminderStore(app).all().filter { it.status != "dismissed" && it.atMillis in now..end }
                        .map { "${dayTime.format(Date(it.atMillis))}: ${it.title} (trove reminder)" }
                    (cal + rem).sorted().joinToString("\n").ifBlank { "Nothing in the next $days days." }
                }
                "spending" -> {
                    val days = a.optInt("days", 30).coerceIn(1, 400)
                    val since = System.currentTimeMillis() - days * 86_400_000L
                    val merchant = a.optString("merchant").lowercase(Locale.ROOT)
                    val rows = app.database.dao().observeAllExpenses().first()
                        .filter { it.type == TxnType.EXPENSE && it.timestamp >= since && (merchant.isBlank() || merchant in it.merchant.lowercase(Locale.ROOT)) }
                    if (rows.isEmpty()) "No spending found."
                    else {
                        val top = rows.groupBy { it.merchant }.mapValues { (_, v) -> v.sumOf { it.amount } }.entries.sortedByDescending { it.value }.take(10)
                        "Total ₹%,.0f over %d payments in the last %d days.\nTop: ".format(rows.sumOf { it.amount }, rows.size, days) +
                            top.joinToString("; ") { "${it.key} ₹%,.0f".format(it.value) } +
                            (if (merchant.isNotBlank()) "\nPayments:\n" + rows.sortedByDescending { it.timestamp }.take(15).joinToString("\n") { "${day.format(Date(it.timestamp))}: ${it.merchant} ₹%,.0f".format(it.amount) } else "")
                    }
                }
                "weather" -> {
                    val place = a.optString("place")
                    val w = if (place.isBlank()) com.keepsakeai.app.weather.WeatherRepo.cached(app) ?: com.keepsakeai.app.weather.WeatherRepo.refresh(app)
                    else com.keepsakeai.app.weather.WeatherRepo.forecastFor(app, place)
                    w?.let { x ->
                        "Now ${x.now.temp.toInt()}° ${com.keepsakeai.app.weather.WeatherMath.label(x.now.code)}.\n" + x.days.take(7).joinToString("\n") { d ->
                            "${d.date}: ${d.min.toInt()}–${d.max.toInt()}°, ${com.keepsakeai.app.weather.WeatherMath.label(d.code)}, rain ${d.rainChance ?: 0}%"
                        }
                    } ?: "No forecast available."
                }
                "read_page" -> {
                    val url = a.optString("url")
                    com.keepsakeai.app.capture.LinkContentExtractor.fetch(url)?.let { "${it.title}\n${it.bodyText}" }?.take(6000) ?: "Couldn't read that page."
                }
                "web_search" -> app.mindPilotClient.webAnswer(a.optString("query"))?.take(3000) ?: "Web search isn't available right now."
                "maps_search" -> {
                    val near = if (a.optBoolean("near_me")) com.keepsakeai.app.context.DeviceContext.currentLatLng(app) else null
                    app.mindPilotClient.mapsAnswer(a.optString("query"), near)?.take(3500) ?: "Maps search isn't available right now."
                }
                "open_list" -> {
                    val kinds = setOf("watch", "try_place", "read", "listen", "cook", "event", "meet", "photograph", "visit", "learn")
                    val open = app.database.dao().openIntents().filter { it.kind in kinds }.take(40)
                    val taste = com.keepsakeai.app.explore.TasteProfile.line(
                        com.keepsakeai.app.explore.TasteProfile.build(app.database.dao().getRecentMemories(800))
                    )
                    (if (open.isEmpty()) "Nothing on the list." else open.joinToString("\n") { i ->
                        "- ${i.kind}: ${i.subject}" + (i.place?.let { " ($it)" } ?: "") + (i.person?.let { " with $it" } ?: "") + (i.memoryId?.let { " [card #$it]" } ?: "")
                    }) + if (taste.isNotBlank()) "\n\n$taste" else ""
                }
                "person" -> {
                    val n = a.optString("name").lowercase(Locale.ROOT)
                    val e = EntityStore(app).all().filter { it.type == "person" && (n in it.name.lowercase(Locale.ROOT) || it.name.lowercase(Locale.ROOT) in n) }
                    if (e.isEmpty()) "Nothing saved about that person."
                    else e.joinToString("\n\n") { p -> "${p.name}:\n" + p.notes.takeLast(15).joinToString("\n") { "- ${it.note}" } }
                }
                else -> "Unknown tool."
            }
        }.getOrElse { "That didn't work: ${it.message?.take(80)}" }
    }

    private fun cardLine(m: MemoryEntity) = "#${m.id} ${m.title} [${m.collectionName}] — ${m.aiSummary.take(220)}" + (m.sourceUrl?.let { " <$it>" } ?: "")

    // ── Turning a proposed tool call into an action in the inbox ─────────────────────────────

    /** A readable line for the inbox. */
    fun describe(name: String, a: JSONObject): String = when (name) {
        "add_todo" -> "Add to-do: ${a.optString("text")}" + a.optString("due").takeIf { it.isNotBlank() }?.let { " (due $it)" }.orEmpty()
        "add_reminder" -> "Remind you: ${a.optString("title")} · ${a.optString("when")}"
        "add_calendar_event" -> "Add to calendar: ${a.optString("title")} · ${a.optString("start")}"
        "save_note" -> "Save a card: ${a.optString("title")}"
        "rename_card" -> "Rename a card to \"${a.optString("title")}\""
        "close_todo" -> "Mark a to-do done"
        "open_link" -> "Open: ${a.optString("label")}"
        "reach" -> "Call ${a.optString("name")}"
        "concert_interested" -> "Keep on your list: ${a.optString("title")} · ${a.optString("date")}"
        "split_bill" -> "Track who owes you"
        "add_expiry" -> "Keep as an expiry: ${a.optString("title")}"
        "gift_idea" -> "Gift for ${a.optString("person")}: ${a.optString("idea")}" + (a.optDouble("price").takeIf { !it.isNaN() && it > 0 }?.let { " · ₹${it.toLong()}" } ?: "")
        else -> name
    }

    private val dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private fun parseWhen(s: String): Long? = runCatching {
        LocalDateTime.parse(s.trim().replace("T", " ").take(16), dtf).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull() ?: runCatching { LocalDate.parse(s.trim().take(10)).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()

    /**
     * Carries out an approved action. Returns what undo needs (or null if it can't be undone), or throws with a
     * reason. [context] must be an Activity for actions that open another app.
     */
    suspend fun apply(context: Context, a: AgentAction): String? = withContext(Dispatchers.IO) {
        val app = context.applicationContext as MindSpaceApp
        val x = JSONObject(a.args)
        when (a.tool) {
            "add_todo" -> {
                val t = TodoStore(app).add(x.optString("text"), x.optString("due").takeIf { it.isNotBlank() }?.let { parseWhen(it) }) ?: error("Empty to-do")
                JSONObject().put("todo", t.id).toString()
            }
            "add_reminder" -> {
                val at = parseWhen(x.optString("when")) ?: error("Couldn't read the time")
                val r = ReminderStore(app).add(force = true, r = KeepReminder(System.currentTimeMillis(), x.optString("title").take(120), at, "event", 0L, status = "scheduled"))
                runCatching { com.keepsakeai.app.worker.ReminderWorker.schedule(app, r) }
                JSONObject().put("reminder", r.id).toString()
            }
            "save_note" -> {
                // Stay markers become booking links and place markers plain names, as in Pilot.
                val text = com.keepsakeai.app.ai.PlaceMarkers.parse(x.optString("text")).text
                val title = x.optString("title").take(120)
                val embed = runCatching { app.vectorSearch.embedText("$title $text") }.getOrNull()
                val extraTags = x.optString("tags").split(",").map { it.trim() }.filter { it.isNotBlank() }
                val id = app.database.dao().insertMemory(
                    MemoryEntity(
                        title = title, rawContent = text, aiSummary = text.lineSequence().firstOrNull { it.isNotBlank() }?.take(200).orEmpty(),
                        collectionName = x.optString("collection").ifBlank { "Plans" }, source = CaptureSource.TEXT_NOTE,
                        tagsCsv = (listOf("agent", a.agent.name.lowercase(Locale.ROOT)) + extraTags).distinct().joinToString(","),
                        embeddingCsv = embed?.let { app.vectorSearch.encodeVector(it) }.orEmpty(),
                        photoUrisCsv = x.optString("photos"),
                        createdAt = x.optLong("created", 0L).takeIf { it > 0 } ?: System.currentTimeMillis(),
                        lat = if (x.has("lat") && !x.isNull("lat")) x.optDouble("lat") else null,
                        lng = if (x.has("lng") && !x.isNull("lng")) x.optDouble("lng") else null,
                    )
                )
                JSONObject().put("card", id).toString()
            }
            "concert_interested" -> {
                // A card with the details and ticket link, and a "go to" intent on its date (agenda, nudges, ticket email closes it).
                val date = java.time.LocalDate.parse(x.getString("date"))
                val at = date.atTime(19, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                val text = buildString {
                    append(x.optString("event")).append('\n')
                    append("When: ").append(date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH))).append('\n')
                    append("Where: ").append(x.optString("venue")).append(x.optString("city").takeIf { it.isNotBlank() }?.let { ", $it" } ?: "").append('\n')
                    x.optString("price").takeIf { it.isNotBlank() }?.let { append("Tickets: ").append(it).append('\n') }
                    x.optString("url").takeIf { it.isNotBlank() }?.let { append(it).append('\n') }
                    x.optString("why").takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
                }
                val title = x.optString("title").take(120)
                val id = app.database.dao().insertMemory(
                    MemoryEntity(title = title, rawContent = text, aiSummary = text.lineSequence().first().take(200),
                        collectionName = "Events", source = CaptureSource.TEXT_NOTE, tagsCsv = "concert,agent,concerts")
                )
                val intent = com.keepsakeai.app.intents.engine.IntentEngine.add(app, "event", title, id, dueAt = at)
                JSONObject().put("card", id).put("intent", intent.id).toString()
            }
            "add_expiry" -> {
                // Shows in expiries with its alerts; the Renewals helper and Radar pick it up from there.
                val at = x.getLong("at")
                val r = ReminderStore(app).add(force = true, r = KeepReminder(at + x.optString("uri").hashCode(), "${x.optString("title")} ends".take(80), at,
                    com.keepsakeai.app.expiry.Expiries.KIND, 0L, hasTime = false))
                JSONObject().put("reminder", r.id).toString()
            }
            "gift_idea" -> {
                // On their gift list: Look-out watches the price, the agenda and nudges remind before the day.
                val by = x.optString("by").takeIf { it.isNotBlank() }?.let { parseWhen(it) }
                val subject = x.optString("idea").take(100)
                val i = com.keepsakeai.app.intents.engine.IntentEngine.add(app, "gift", subject, null, person = x.optString("person"), dueAt = by,
                    target = x.optDouble("price").takeIf { !it.isNaN() && it > 0 })
                JSONObject().put("intent", i.id).toString()
            }
            "split_bill" -> {
                val store = com.keepsakeai.app.intents.OwedStore(app)
                val people = x.getJSONArray("people")
                val ids = JSONArray()
                val now = System.currentTimeMillis()
                for (k in 0 until people.length()) {
                    val p = people.getString(k)
                    val id = now + k
                    store.add(com.keepsakeai.app.intents.Owed(id, p, x.optDouble("each"), true, x.optString("what"), x.optLong("memoryId"), now))
                    ids.put(id)
                }
                runCatching { com.keepsakeai.app.intents.engine.IntentEngine.reconcile(app, force = true) }
                JSONObject().put("owed", ids).toString()
            }
            "rename_card" -> {
                val m = app.database.dao().getMemoryById(x.optLong("id")) ?: error("That card is gone")
                app.database.dao().updateMemory(m.copy(title = x.optString("title").take(120)))
                JSONObject().put("card", m.id).put("old", m.title).toString()
            }
            "close_todo" -> {
                val store = TodoStore(app)
                val t = store.all().firstOrNull { it.id == x.optLong("id") } ?: error("That to-do is gone")
                if (!t.done) store.toggle(t.id)
                runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(app, t.id) }
                JSONObject().put("closed", t.id).toString()
            }
            "add_calendar_event" -> {
                val start = parseWhen(x.optString("start")) ?: error("Couldn't read the time")
                val end = parseWhen(x.optString("end")) ?: (start + 60 * 60_000L)
                val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, x.optString("title"))
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                    .putExtra(CalendarContract.Events.EVENT_LOCATION, x.optString("location"))
                    .putExtra(CalendarContract.Events.DESCRIPTION, x.optString("notes"))
                withContext(Dispatchers.Main) { context.startActivity(i) }
                null
            }
            "open_link" -> {
                withContext(Dispatchers.Main) { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(x.optString("url")))) }
                null
            }
            "reach" -> {
                withContext(Dispatchers.Main) { com.keepsakeai.app.people.Reach.dial(context, x.optString("phone")) }
                null
            }
            else -> null
        }
    }

    /** Takes back what [apply] did. */
    suspend fun undo(context: Context, a: AgentAction) = withContext(Dispatchers.IO) {
        val app = context.applicationContext as MindSpaceApp
        val u = a.undo?.let { JSONObject(it) } ?: return@withContext
        if (u.has("todo")) TodoStore(app).remove(u.getLong("todo"))
        if (u.has("reminder")) {
            runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(app, u.getLong("reminder")) }
            ReminderStore(app).remove(u.getLong("reminder"))
        }
        if (u.has("card") && !u.has("old")) app.database.dao().getMemoryById(u.getLong("card"))?.let { app.database.dao().deleteMemory(it) }
        if (u.has("card") && u.has("old")) app.database.dao().getMemoryById(u.getLong("card"))?.let { app.database.dao().updateMemory(it.copy(title = u.getString("old"))) }
        if (u.has("intent")) runCatching { com.keepsakeai.app.intents.engine.IntentEngine.setStatus(app, u.getLong("intent"), com.keepsakeai.app.intents.engine.IntentMatch.DISMISSED, "undo") }
        if (u.has("owed")) u.getJSONArray("owed").let { arr -> val s = com.keepsakeai.app.intents.OwedStore(app); for (k in 0 until arr.length()) s.setSettled(arr.getLong(k)) }
        if (u.has("closed")) TodoStore(app).let { s -> if (s.all().firstOrNull { it.id == u.getLong("closed") }?.done == true) s.toggle(u.getLong("closed")) }
    }
}
