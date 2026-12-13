package com.keepsakeai.app.intents

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.ai.CaptureIntent
import com.keepsakeai.app.context.DeviceContext
import com.keepsakeai.app.data.preferences.EntityStore
import com.keepsakeai.app.data.preferences.TodoStore
import com.keepsakeai.app.explore.Explorations
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What trove does with each intent found in a capture. Runs in the background after the memory is saved. */
object IntentActions {
    const val WHERE_TO_WATCH = "Where to watch"
    const val WHERE_TO_GET = "Where to get it"
    const val TRIP_PLAN = "Trip plan"
    const val HOW_TO_CANCEL = "How to cancel"
    const val ON_MAPS = "On the map"

    private fun today() = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date())

    /** "a mall", "any pharmacy", "the nearest ATM": a kind of place rather than one place. */
    fun isGenericPlace(p: String): Boolean =
        Regex("^(?:a|an|any|some|the nearest|nearest|the closest|closest)\\s", RegexOption.IGNORE_CASE).containsMatchIn(p.trim())

    /**
     * Where a named place is: the phone's geocoder first; if it doesn't know the name (common for smaller
     * Indian venues), look up the street address with Gemini and geocode that.
     */
    suspend fun findSpot(app: MindSpaceApp, name: String, area: String?): Pair<Double, Double>? {
        DeviceContext.coordsFor(app, listOfNotNull(name, area).joinToString(", "))?.let { return it }
        val address = app.mindPilotClient.intentLookup("address", name, area)
            ?.lines()?.firstOrNull { it.isNotBlank() }?.trim()?.removeSurrounding("**")
            ?.takeIf { it.length > 8 && !it.contains("NONE", true) } ?: return null
        return DeviceContext.coordsFor(app, address)
    }

    /** Location line as saved in memory text, replacing an existing one. */
    fun withLocation(raw: String, lat: Double, lng: Double, name: String): String {
        val line = String.format(Locale.US, "Location: %.5f, %.5f (near %s)", lat, lng, name)
        val existing = Regex("(?m)^Location: .*$")
        return if (existing.containsMatchIn(raw)) raw.replace(existing, line) else raw.trimEnd() + "\n\n" + line
    }

    fun mapsLink(q: String) = "[Google Maps](https://www.google.com/maps/search/?api=1&query=${URLEncoder.encode(q, "UTF-8")})"

    suspend fun apply(app: MindSpaceApp, memoryId: Long, intents: List<CaptureIntent>, near: String?, productHandled: Boolean, findWhereToBuy: suspend (String) -> Unit) {
        val now = System.currentTimeMillis()
        intents.forEach { i ->
            // The intents engine keeps every one, whatever happens below.
            val recorded = runCatching { com.keepsakeai.app.intents.engine.IntentEngine.record(app, memoryId, i) }.getOrNull()
            // Kinds with a date (pay a bill, renew, book, call…) get a reminder the day before and on the day.
            val kind = com.keepsakeai.app.intents.engine.IntentKinds.of(i.type)
            // Only while it's still open: re-reading a card whose bill you already paid or dismissed adds nothing.
            if (recorded != null && kind?.hasDue == true && recorded.status == com.keepsakeai.app.intents.engine.IntentMatch.OPEN) recorded.dueAt?.let { due ->
                runCatching {
                    val r = com.keepsakeai.app.data.preferences.KeepReminder(
                        id = now + recorded.id, title = "${kind.label.replaceFirstChar { it.uppercase() }} ${i.subject}".take(60),
                        atMillis = due, kind = "task", memoryId = memoryId, status = "scheduled", hasTime = false
                    )
                    val store = com.keepsakeai.app.data.preferences.ReminderStore(app)
                    // Already reminding you about this (another SMS or email for the same bill)? Leave it at one.
                    val kept = store.add(r)
                    if (kept.id == r.id) {
                        val at = com.keepsakeai.app.worker.ReminderWorker.schedule(app, r).first()
                        store.update(r.id) { it.copy(notifyAt = at) }
                    }
                }
            }
            runCatching {
                when (i.type) {
                    "gift" -> {
                        i.person?.let { EntityStore(app).addMention("person", it, "gift idea: ${i.subject}", memoryId, now) }
                        addTags(app, memoryId, "gift idea")
                        if (!productHandled) findWhereToBuy(i.subject)
                    }
                    "owe" -> {
                        val person = i.person ?: return@runCatching
                        val toMe = i.direction != "i_owe"
                        OwedStore(app).add(Owed(now + memoryId + person.hashCode(), person, i.amount, toMe, i.subject, memoryId, now))
                        val amt = i.amount?.let { "₹" + java.text.NumberFormat.getIntegerInstance(Locale("en", "IN")).format(Math.round(it)) } ?: "money"
                        EntityStore(app).addMention("person", person, if (toMe) "owes you $amt" else "you owe them $amt", memoryId, now)
                        addTags(app, memoryId, "money owed")
                    }
                    "watch", "read" -> {
                        updateMemory(app, memoryId) { it.copy(collectionName = "Watch Later") }
                        addTags(app, memoryId, *listOfNotNull(if (i.type == "watch") "to watch" else "to read", i.person?.let { "with $it" }).toTypedArray())
                        app.mindPilotClient.intentLookup(i.type, i.subject, near)?.let { answer ->
                            // A film or show that isn't out yet: keep its date for release-day reminders.
                            val (text, release) = com.keepsakeai.app.places.Releases.extract(answer)
                            release?.let { (date, where) -> com.keepsakeai.app.places.Releases.add(app, memoryId, i.subject, date, where) }
                            saveLookup(app, memoryId, if (i.type == "watch") WHERE_TO_WATCH else WHERE_TO_GET, i.subject, text)
                        }
                    }
                    "trip" -> {
                        addTags(app, memoryId, "trip")
                        // The plan and the travel/stays are asked for at the same time; whichever parts come back are saved.
                        val parts = kotlinx.coroutines.coroutineScope {
                            listOf("trip", "trip_travel").map { t ->
                                async { app.mindPilotClient.intentLookup(t, i.subject, near, i.place) }
                            }.awaitAll()
                        }.filterNotNull()
                        if (parts.isNotEmpty()) saveLookup(app, memoryId, TRIP_PLAN, i.subject, parts.joinToString("\n\n"))
                    }
                    "cancel" -> {
                        TodoStore(app).add("Cancel ${i.subject}", null, memoryId)
                        app.mindPilotClient.intentLookup("cancel", i.subject, near)?.let { saveLookup(app, memoryId, HOW_TO_CANCEL, i.subject, it) }
                    }
                    "try_place" -> {
                        val query = listOfNotNull(i.subject, i.place ?: near).joinToString(", ")
                        // The place's own spot for nearby reminders. Never fall back to where the note was saved.
                        val at = findSpot(app, i.subject, i.place ?: near)
                        updateMemory(app, memoryId) { m ->
                            val raw = if (at != null) com.keepsakeai.app.places.BucketList.withSpot(m.rawContent, at.first, at.second, i.subject) else m.rawContent
                            m.copy(rawContent = Explorations.setLookup(raw, today(), ON_MAPS, i.subject, mapsLink(query)))
                        }
                        EntityStore(app).addMention("place", i.subject, "want to try", memoryId, now)
                        addTags(app, memoryId, *listOfNotNull("to try", i.kind, i.person?.let { "with $it" }).toTypedArray())
                        PlaceAlerts.sync(app)
                    }
                    "place_task" -> {
                        val where = i.place ?: return@runCatching
                        val todo = TodoStore(app).add("${i.subject.replaceFirstChar { it.uppercase() }} (at $where)", null, memoryId)
                        val spots = resolveSpots(app, where, near)
                        PlaceTaskStore(app).add(PlaceTask(now + memoryId, i.subject, where, spots, todo?.id, memoryId))
                        PlaceAlerts.sync(app)
                        addTags(app, memoryId, "errand")
                    }
                }
            }
        }
    }

    /** Real spots for an errand: the named place, or the 2-3 nearest of a kind ("a mall") near where you are. */
    private suspend fun resolveSpots(app: MindSpaceApp, where: String, near: String?): List<TaskSpot> {
        if (!isGenericPlace(where)) {
            return listOfNotNull(DeviceContext.coordsFor(app, listOfNotNull(where, near).joinToString(", "))?.let { TaskSpot(where, it.first, it.second) })
        }
        val here = near ?: DeviceContext.currentLatLng(app)?.let { (la, ln) -> DeviceContext.placeNameAt(app, la, ln) } ?: return emptyList()
        val json = app.mindPilotClient.intentLookup("nearby", where.replace(Regex("^(?:a|an|any|some|the nearest|nearest|the closest|closest)\\s+", RegexOption.IGNORE_CASE), ""), here)
            ?: return emptyList()
        val arr = runCatching { JSONArray(json.substring(json.indexOf('['), json.lastIndexOf(']') + 1)) }.getOrNull() ?: return emptyList()
        return List(arr.length()) { k -> arr.optJSONObject(k) }.filterNotNull().take(3).mapNotNull { o ->
            val name = o.optString("name").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            DeviceContext.coordsFor(app, "$name, ${o.optString("area")}")?.let { TaskSpot(name, it.first, it.second) }
        }
    }

    private suspend fun updateMemory(app: MindSpaceApp, id: Long, change: (com.keepsakeai.app.data.local.MemoryEntity) -> com.keepsakeai.app.data.local.MemoryEntity) {
        val dao = app.database.dao()
        val m = dao.observeMemory(id).first() ?: return
        val u = change(m)
        val vec = app.vectorSearch.embedText(Explorations.embedText(u.title, u.aiSummary, u.rawContent, u.tagsCsv))
        dao.updateMemory(u.copy(embeddingCsv = app.vectorSearch.encodeVector(vec)))
    }

    private suspend fun addTags(app: MindSpaceApp, id: Long, vararg tags: String) = updateMemory(app, id) { m ->
        m.copy(tagsCsv = (m.tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() } + tags).distinct().joinToString(","))
    }

    private suspend fun saveLookup(app: MindSpaceApp, id: Long, label: String, subject: String, answer: String) = updateMemory(app, id) { m ->
        m.copy(rawContent = Explorations.setLookup(m.rawContent, today(), label, subject, Explorations.clean(com.keepsakeai.app.ai.PlaceMarkers.parse(answer).text)))
    }
}
