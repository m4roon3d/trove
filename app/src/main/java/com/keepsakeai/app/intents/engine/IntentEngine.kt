package com.keepsakeai.app.intents.engine

import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.ai.CaptureIntent
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.data.local.IntentEventEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.intents.engine.IntentMatch.DISMISSED
import com.keepsakeai.app.intents.engine.IntentMatch.DONE
import com.keepsakeai.app.intents.engine.IntentMatch.OPEN
import com.keepsakeai.app.intents.engine.IntentMatch.SNOOZED
import com.keepsakeai.app.places.BucketList
import com.keepsakeai.app.places.Together
import com.keepsakeai.app.travel.Trips
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.NumberFormat
import java.util.Locale

/**
 * The intents engine: one place that knows everything you mean to do, whichever feature it came from, and moves
 * each one along (open → done) from what you say, what you tick, and what happens (a payment, an email).
 *
 * Existing features keep working as before; the engine records them (record/reconcile) and writes back the few
 * things they rely on (the bucket list's "ticked off" tag).
 */
object IntentEngine {
    private val lock = Mutex()
    private val bucketKinds = setOf("watch", "read", "try_place")

    private fun rupees(v: Double) = "₹" + NumberFormat.getIntegerInstance(Locale("en", "IN")).format(Math.round(v))

    private suspend fun log(app: MindSpaceApp, id: Long, type: String, note: String = "") =
        app.database.dao().insertIntentEvent(IntentEventEntity(intentId = id, type = type, note = note))

    /** Adds an intent if it's new; returns it either way. */
    suspend fun upsert(app: MindSpaceApp, draft: IntentEntity, note: String = ""): IntentEntity {
        val dao = app.database.dao()
        dao.intentByKey(draft.dedupeKey)?.let { return it }
        val id = dao.insertIntent(draft)
        if (id > 0) { log(app, id, "created", note.ifBlank { draft.source }); return draft.copy(id = id) }
        return dao.intentByKey(draft.dedupeKey) ?: draft
    }

    /** From a capture: what the AI understood. */
    suspend fun record(app: MindSpaceApp, memoryId: Long, i: CaptureIntent): IntentEntity? {
        if (IntentKinds.of(i.type) == null) return null
        val subject = i.subject.ifBlank { i.person ?: return null }
        return upsert(
            app, IntentEntity(
                dedupeKey = IntentMatch.key(i.type, memoryId, subject), kind = i.type, subject = subject, memoryId = memoryId,
                person = i.person, place = i.place, dueAt = IntentMatch.parseDue(i.due), amount = i.amount, source = "ai",
            )
        )
    }

    /** Something you added by hand ("+ intent" on a card). */
    suspend fun add(app: MindSpaceApp, kind: String, subject: String, memoryId: Long?, person: String? = null, dueAt: Long? = null): IntentEntity =
        upsert(app, IntentEntity(dedupeKey = IntentMatch.key(kind, memoryId, subject), kind = kind, subject = subject.trim(),
            memoryId = memoryId, person = person?.trim()?.ifBlank { null }, dueAt = dueAt, source = "manual"))

    /** Done, dismissed, reopened, snoozed: the one way to change an intent's state. */
    suspend fun setStatus(app: MindSpaceApp, id: Long, status: String, note: String = "", snoozeUntil: Long? = null) = lock.withLock {
        val dao = app.database.dao()
        val i = dao.intentById(id) ?: return@withLock
        val now = System.currentTimeMillis()
        dao.updateIntent(i.copy(
            status = status, updatedAt = now, snoozeUntil = if (status == SNOOZED) snoozeUntil else null,
            closedAt = if (status == DONE || status == DISMISSED) now else null,
            evidence = if (status == DONE) note.ifBlank { i.evidence } else i.evidence,
            suggestion = null,
        ))
        log(app, id, status, note)
        writeBack(app, i, status)
    }

    /** Keep the features that came before the engine in step (the bucket list reads its "ticked off" tag). */
    private suspend fun writeBack(app: MindSpaceApp, i: IntentEntity, status: String) {
        val mid = i.memoryId ?: return
        if (i.kind !in bucketKinds) return
        val dao = app.database.dao()
        val m = dao.getRecentMemories(5000).firstOrNull { it.id == mid } ?: return
        val done = status == DONE
        if (BucketList.isDone(m) != done) dao.updateMemory(BucketList.withDone(m, done))
    }

    suspend fun setSuggestion(app: MindSpaceApp, id: Long, text: String?) {
        val dao = app.database.dao()
        val i = dao.intentById(id) ?: return
        dao.updateIntent(i.copy(suggestion = text, updatedAt = System.currentTimeMillis()))
        if (text != null) log(app, id, "evidence", text)
    }

    // ── Evidence: things that happen elsewhere moving intents along ──

    /** A payment was saved. "Toit" ticks off "try Toit"; "BESCOM" closes "pay BESCOM bill"; buying needs a yes. */
    suspend fun onPayment(app: MindSpaceApp, merchant: String, amount: Double, at: Long) {
        if (merchant.isBlank()) return
        val dao = app.database.dao()
        val day = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
        val what = "Paid $merchant ${rupees(amount)} on $day"
        dao.openIntents().filter { i ->
            IntentKinds.of(i.kind)?.evidence?.contains(IntentKinds.Evidence.PAYMENT) == true &&
                i.createdAt <= at + 60_000 && IntentMatch.paymentMatches(i.subject, merchant)
        }.forEach { i ->
            if (i.kind == "buy") {
                setSuggestion(app, i.id, "$what. Bought it?")
                com.keepsakeai.app.delight.NewForYou.add(app, "Bought ${i.subject}?", what, i.memoryId)
            } else {
                setStatus(app, i.id, DONE, what)
                val label = IntentKinds.of(i.kind)?.doneLabel ?: "done"
                com.keepsakeai.app.delight.NewForYou.add(app, "${i.subject}: $label", what, i.memoryId)
            }
        }
    }

    /** An email was saved: a booking confirmation, a cancellation, a refund, a renewal. These need a yes. */
    suspend fun onEmail(app: MindSpaceApp, m: MemoryEntity) {
        val text = "${m.title}\n${m.aiSummary}\n${m.rawContent.take(4000)}"
        app.database.dao().openIntents().filter { i ->
            i.memoryId != m.id && IntentMatch.emailMatches(i.kind, i.subject, text)
        }.forEach { i ->
            val label = IntentKinds.of(i.kind)?.doneLabel ?: "done"
            if (i.kind == "trip") {
                log(app, i.id, "booking", m.title)
            } else {
                setSuggestion(app, i.id, "Email: \"${m.title.take(60)}\". Mark as $label?")
                com.keepsakeai.app.delight.NewForYou.add(app, "${i.subject}: $label?", m.title.take(80), i.memoryId)
            }
        }
    }

    // ── Reconcile: bring in what existing features already know, and follow their changes ──

    private var lastReconcile = 0L

    /** Records intents the older features hold (bucket list, trips, money owed, errands, to-dos). Safe to run often. */
    suspend fun reconcile(app: MindSpaceApp, force: Boolean = false) = lock.withLock {
        val now = System.currentTimeMillis()
        if (!force && now - lastReconcile < 5 * 60_000) return@withLock
        lastReconcile = now
        val dao = app.database.dao()
        val memories = dao.getRecentMemories(5000)
        val existing = dao.allIntents().associateBy { it.dedupeKey }.toMutableMap()

        suspend fun ensure(draft: IntentEntity, done: Boolean) {
            val have = existing[draft.dedupeKey]
            if (have == null) {
                val id = dao.insertIntent(draft.copy(status = if (done) DONE else OPEN, closedAt = if (done) now else null))
                if (id > 0) { log(app, id, "created", "imported"); existing[draft.dedupeKey] = draft.copy(id = id) }
                return
            }
            // Follow the feature: ticked off in the bucket list, or unticked.
            val shouldBe = if (done) DONE else if (have.status == DONE) OPEN else null
            if (shouldBe != null && have.status != shouldBe && have.status != DISMISSED) {
                dao.updateIntent(have.copy(status = shouldBe, updatedAt = now, closedAt = if (shouldBe == DONE) now else null, person = draft.person ?: have.person))
                log(app, have.id, shouldBe, "from the card")
            } else if (draft.person != null && draft.person != have.person) {
                dao.updateIntent(have.copy(person = draft.person, updatedAt = now))
            }
        }

        memories.forEach { m ->
            val tags = m.tagsCsv.lowercase()
            val person = Together.people(m).firstOrNull()
            val subject = BucketList.name(m)
            val kind = when {
                "to watch" in tags -> "watch"
                "to read" in tags -> "read"
                "to try" in tags -> "try_place"
                else -> null
            }
            if (kind != null) {
                val spot = BucketList.spot(m)
                ensure(IntentEntity(dedupeKey = IntentMatch.key(kind, m.id, subject), kind = kind, subject = subject, memoryId = m.id,
                    person = person, lat = spot?.first, lng = spot?.second, source = "feature"), BucketList.isDone(m))
            }
            if ("gift idea" in tags) ensure(IntentEntity(dedupeKey = IntentMatch.key("gift", m.id, m.title), kind = "gift",
                subject = m.title, memoryId = m.id, source = "feature"), false)
            Trips.tripFor(app, m)?.let { t ->
                val done = Trips.status(t, java.time.LocalDate.now()) is Trips.Status.Done
                ensure(IntentEntity(dedupeKey = IntentMatch.key("trip", m.id, t.destination), kind = "trip", subject = t.destination,
                    memoryId = m.id, dueAt = t.start?.atTime(9, 0)?.atZone(java.time.ZoneId.systemDefault())?.toInstant()?.toEpochMilli(),
                    source = "feature"), done)
            }
        }
        runCatching {
            com.keepsakeai.app.intents.OwedStore(app).all().forEach { o ->
                val subject = "${o.person}${o.what.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}"
                ensure(IntentEntity(dedupeKey = IntentMatch.key("owe", o.memoryId, subject), kind = "owe", subject = subject,
                    memoryId = o.memoryId, person = o.person, amount = o.amount, source = "feature"), o.settled)
            }
        }
        runCatching {
            com.keepsakeai.app.intents.PlaceTaskStore(app).open(app).forEach { t ->
                ensure(IntentEntity(dedupeKey = IntentMatch.key("place_task", t.memoryId, t.task), kind = "place_task", subject = t.task,
                    memoryId = t.memoryId, place = t.placeAsSaid, source = "feature"), false)
            }
        }
        runCatching {
            com.keepsakeai.app.data.preferences.TodoStore(app).all().forEach { t ->
                ensure(IntentEntity(dedupeKey = IntentMatch.key("todo", t.memoryId, t.text), kind = "todo", subject = t.text,
                    memoryId = t.memoryId, dueAt = t.due, source = "feature"), t.done)
            }
        }
    }

    /** One line per open intent, for Pilot to know what you're meaning to do. */
    suspend fun pilotContext(app: MindSpaceApp, max: Int = 25): String {
        val open = app.database.dao().openIntents().filter { IntentMatch.isOpen(it) }
            .sortedWith(compareBy<IntentEntity> { it.dueAt ?: Long.MAX_VALUE }.thenByDescending { it.createdAt }).take(max)
        if (open.isEmpty()) return ""
        return "Things the user means to do (open intents):\n" + open.joinToString("\n") { "- ${it.subject} (${IntentMatch.chip(it)})" }
    }
}
