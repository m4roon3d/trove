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

    private fun rupees(v: Double) = IntentMatch.rupees(v)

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
        val params = org.json.JSONObject().apply {
            i.every?.let { put("every", it) }
            i.target?.let { put("target", it) }
            i.category?.let { put("category", it) }
        }
        // "Diwali shopping" with no date: the festival's own date.
        val due = IntentMatch.parseDue(i.due) ?: if (i.type == "festival") com.keepsakeai.app.delight.Festivals.nextNamed(subject)
            ?.from?.atTime(9, 0)?.atZone(java.time.ZoneId.systemDefault())?.toInstant()?.toEpochMilli() else null
        val saved = upsert(
            app, IntentEntity(
                dedupeKey = IntentMatch.key(i.type, memoryId, subject), kind = i.type, subject = subject, memoryId = memoryId,
                person = i.person, place = i.place, dueAt = due, amount = i.amount, source = "ai", paramsJson = params.toString(),
            )
        )
        if (IntentKinds.isOngoing(saved.kind)) refreshProgress(app, saved)
        return saved
    }

    /** Something you added by hand ("+ intent" on a card). */
    suspend fun add(app: MindSpaceApp, kind: String, subject: String, memoryId: Long?, person: String? = null, dueAt: Long? = null,
                    target: Double? = null): IntentEntity {
        val saved = upsert(app, IntentEntity(dedupeKey = IntentMatch.key(kind, memoryId, subject), kind = kind, subject = subject.trim(),
            memoryId = memoryId, person = person?.trim()?.ifBlank { null }, dueAt = dueAt, source = "manual",
            paramsJson = org.json.JSONObject().apply { target?.let { put("target", it) } }.toString()))
        if (IntentKinds.isOngoing(kind)) refreshProgress(app, saved)
        return saved
    }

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
        if (status == DONE || status == DISMISSED) quietReminders(app, i)
        if (status == DONE) repeat(app, i, now)
    }

    /** A repeating intent that's done comes round again: next month's SIP, next year's birthday, the next service. */
    private suspend fun repeat(app: MindSpaceApp, i: IntentEntity, now: Long) {
        if (IntentKinds.isOngoing(i.kind)) return
        val every = IntentMatch.every(i) ?: return
        val dao = app.database.dao()
        // Birthdays keep their date; others count from when it was done.
        val from = if (i.kind == "birthday") (i.dueAt ?: now) else now
        var due = IntentMatch.nextDue(from, every)
        while (due < now) due = IntentMatch.nextDue(due, every)
        val key = IntentMatch.repeatKey(i, due)
        if (dao.intentByKey(key) != null) return
        val id = dao.insertIntent(i.copy(id = 0, dedupeKey = key, status = OPEN, dueAt = due, snoozeUntil = null, suggestion = null,
            evidence = null, createdAt = now, updatedAt = now, closedAt = null, lastNudgedAt = null, source = "repeat"))
        if (id > 0) log(app, id, "created", "repeat of #${i.id}")
    }

    /** A check-in for a habit, or money put towards a goal. Doesn't close it. */
    suspend fun checkIn(app: MindSpaceApp, id: Long, amount: Double? = null) {
        val dao = app.database.dao()
        val i = dao.intentById(id) ?: return
        log(app, id, "checkin", amount?.let { "%.2f".format(Locale.ROOT, it) } ?: "")
        refreshProgress(app, i)
    }

    /** Works out "2 of 3 this week" / "₹40,000 of ₹2,00,000" / "₹5,200 of ₹8,000 this month" and keeps it on the row. */
    suspend fun refreshProgress(app: MindSpaceApp, i0: IntentEntity, now: Long = System.currentTimeMillis()) {
        val dao = app.database.dao()
        val i = dao.intentById(i0.id) ?: return
        val target = IntentMatch.target(i)
        val done: Double = when (IntentKinds.of(i.kind)?.progress) {
            IntentKinds.Progress.CHECKINS -> {
                val from = IntentMatch.weekStart(now)
                dao.intentEvents(i.id).count { it.type == "checkin" && it.at >= from }.toDouble()
            }
            IntentKinds.Progress.AMOUNT -> dao.intentEvents(i.id).filter { it.type == "checkin" }.sumOf { it.note.toDoubleOrNull() ?: 0.0 }
            IntentKinds.Progress.BUDGET -> {
                val from = IntentMatch.monthStart(now)
                val cat = IntentMatch.params(i).optString("category").takeIf { it.isNotBlank() }
                    ?: listOf("Food", "Transport", "Shopping", "Bills", "Health", "Entertainment").firstOrNull { i.subject.contains(it, true) }
                dao.getAllExpenses().filter { e ->
                    e.type == com.keepsakeai.app.data.local.TxnType.EXPENSE && e.timestamp >= from &&
                        (if (cat != null) e.category.equals(cat, true) else IntentMatch.paymentMatches(i.subject, e.merchant))
                }.sumOf { it.amount }
            }
            else -> return
        }
        val text = IntentMatch.progressText(i.kind, done, target)
        var next = IntentMatch.withParam(i, "progress", text)
        // Goal reached, or a budget gone over: say so once.
        if (target != null && done >= target) {
            val mark = if (i.kind == "budget") java.time.YearMonth.now().toString() else "reached"
            if (IntentMatch.params(i).optString("told") != mark) {
                next = IntentMatch.withParam(next, "told", mark)
                when (i.kind) {
                    "goal" -> { next = next.copy(suggestion = "You've reached ${IntentMatch.rupees(target)}. Mark it reached?")
                        com.keepsakeai.app.delight.NewForYou.add(app, "${i.subject}: target reached", text.orEmpty(), i.memoryId) }
                    "budget" -> com.keepsakeai.app.delight.NewForYou.add(app, "${i.subject}: over budget", text.orEmpty(), i.memoryId)
                    "habit" -> com.keepsakeai.app.delight.NewForYou.add(app, "${i.subject}: week done", text.orEmpty(), i.memoryId)
                }
            }
        }
        if (next != i) dao.updateIntent(next.copy(updatedAt = now))
    }

    /** Keep the features that came before the engine in step (the bucket list reads its "ticked off" tag). */
    /** Done or dismissed: its due-date reminders stop too, so the card doesn't keep coming back. */
    private fun quietReminders(app: MindSpaceApp, i: IntentEntity) = runCatching {
        val store = com.keepsakeai.app.data.preferences.ReminderStore(app)
        store.all().filter { r ->
            r.status != "dismissed" && (i.memoryId == null || r.memoryId == i.memoryId || r.memoryId == 0L) &&
                (r.title.contains(i.subject, ignoreCase = true) || com.keepsakeai.app.calendar.SettledEvents.sameSubject(r.title, i.subject)) &&
                (i.dueAt == null || kotlin.math.abs(r.atMillis - i.dueAt) < 2 * 86_400_000L)
        }.forEach { r ->
            runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(app, r.id) }
            store.update(r.id) { it.copy(status = "dismissed", notifyAt = 0L) }
        }
    }

    private suspend fun writeBack(app: MindSpaceApp, i: IntentEntity, status: String) {
        // Settled here → settled in Spend's money-owed list too.
        if (i.kind == "owe" && status == DONE) runCatching {
            val store = com.keepsakeai.app.intents.OwedStore(app)
            store.all().filter { !it.settled && it.memoryId == i.memoryId && it.person.equals(i.person, true) && (i.amount == null || it.amount == i.amount) }
                .forEach { store.setSettled(it.id) }
        }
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
        dao.openIntents().filter { it.kind == "budget" }.forEach { refreshProgress(app, it) }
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
        if (settleTodosAndReminders(app, merchant, at, what) > 0) runCatching { reconcile(app, force = true) }
    }

    /** "Pay Airtel mobile bill" as a to-do or a reminder: the Airtel payment ticks it off and stops the reminder. */
    /** Returns how many to-dos and reminders it ticked off. */
    private fun settleTodosAndReminders(app: MindSpaceApp, merchant: String, at: Long, what: String): Int {
        var any = 0
        val todos = com.keepsakeai.app.data.preferences.TodoStore(app)
        val reminders0 = com.keepsakeai.app.data.preferences.ReminderStore(app)
        todos.all().filter { !it.done && it.createdAt <= at + 3 * DAY && IntentMatch.settlesByPayment(it.text, it.due, merchant, at) }.forEach { t ->
            todos.update(t.id) { it.copy(done = true, doneAt = at) }
            reminders0.update(t.id) { it.copy(status = "dismissed") }
            runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(app, t.id) }
            com.keepsakeai.app.delight.NewForYou.add(app, "Ticked off: ${t.text}", what, t.memoryId)
            any++
        }
        val reminders = com.keepsakeai.app.data.preferences.ReminderStore(app)
        reminders.all().filter { r ->
            r.isUpcoming() && !com.keepsakeai.app.expiry.Expiries.isExpiry(r) && IntentMatch.settlesByPayment(r.title, r.atMillis, merchant, at)
        }.forEach { r ->
            reminders.update(r.id) { it.copy(status = "dismissed") }
            runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(app, r.id) }
            any++
        }
        return any
    }

    /** Money came in. Matches what you were waiting for by amount; needs a yes. */
    /**
     * A credit card bill was paid (from the bank's debit message or the card company's "payment received").
     * It's filed under transfers, not spending, but it still ticks off "Pay credit card bill" and stops its reminders.
     * Safe to call more than once for the same payment.
     */
    suspend fun onCardBillPaid(app: MindSpaceApp, amount: Double, at: Long, card: String? = null): Int {
        val merchant = "Credit card bill" + (card?.let { " XX$it" } ?: "")
        val day = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
        // To-dos and reminders first, on their own: nothing in the intents bookkeeping below can stop them being ticked off.
        val ticked = runCatching { settleTodosAndReminders(app, merchant, at, "Paid $merchant ${rupees(amount)} on $day") }.getOrDefault(0)
        runCatching { onPayment(app, merchant, amount, at) }
        return ticked
    }

    suspend fun onCredit(app: MindSpaceApp, amount: Double, at: Long) {
        val day = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
        app.database.dao().openIntents().filter { i ->
            val ev = IntentKinds.of(i.kind)?.evidence.orEmpty()
            (IntentKinds.Evidence.CREDIT in ev || IntentKinds.Evidence.REFUND in ev) && i.createdAt <= at + 60_000 &&
                i.suggestion == null && IntentMatch.creditMatches(i.amount, amount)
        }.forEach { i ->
            val label = IntentKinds.of(i.kind)?.doneLabel ?: "done"
            setSuggestion(app, i.id, "${IntentMatch.rupees(amount)} came in on $day. Mark as $label?")
            com.keepsakeai.app.delight.NewForYou.add(app, "${i.subject}: $label?", "${IntentMatch.rupees(amount)} came in on $day", i.memoryId)
        }
    }

    /** A photo was kept: is it the shot you meant to take? */
    suspend fun onPhoto(app: MindSpaceApp, m: MemoryEntity) {
        val have = IntentMatch.tokens("${m.title} ${m.aiSummary} ${m.tagsCsv}")
        app.database.dao().openIntents().filter { i ->
            i.kind == "photograph" && i.memoryId != m.id && i.suggestion == null &&
                (IntentMatch.tokens("${i.subject} ${i.place.orEmpty()}") intersect have).any { it.length >= 4 }
        }.forEach { i -> setSuggestion(app, i.id, "Photo: \"${m.title.take(60)}\". Got the shot?") }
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

        /** [done] = what the feature says; null when it has no say once the intent exists (you tick it here). */
        suspend fun ensure(draft: IntentEntity, done: Boolean?) {
            val have = existing[draft.dedupeKey]
            if (have == null) {
                val id = dao.insertIntent(draft.copy(status = if (done == true) DONE else OPEN, closedAt = if (done == true) now else null))
                if (id > 0) { log(app, id, "created", "imported"); existing[draft.dedupeKey] = draft.copy(id = id) }
                return
            }
            if (done == null) return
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
                subject = m.title, memoryId = m.id, source = "feature"), null)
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
                    memoryId = t.memoryId, place = t.placeAsSaid, source = "feature"), null)
            }
        }
        // Bills already paid before this check existed: the last month's payments settle open "pay …" to-dos and reminders.
        runCatching {
            dao.getAllExpenses().filter { it.type == com.keepsakeai.app.data.local.TxnType.EXPENSE && it.timestamp >= now - 30 * DAY }
                .sortedBy { it.timestamp }
                .forEach { e -> settleTodosAndReminders(app, e.merchant, e.timestamp, "Paid ${e.merchant} ${rupees(e.amount)}") }
        }
        runCatching {
            com.keepsakeai.app.data.preferences.TodoStore(app).all().forEach { t ->
                ensure(IntentEntity(dedupeKey = IntentMatch.key("todo", t.memoryId, t.text), kind = "todo", subject = t.text,
                    memoryId = t.memoryId, dueAt = t.due, source = "feature"), t.done)
            }
        }
        // Warranties, policies and deposits the app already tracks as expiry dates.
        runCatching {
            com.keepsakeai.app.data.preferences.ReminderStore(app).all().filter { com.keepsakeai.app.expiry.Expiries.isExpiry(it) }.forEach { r ->
                val kind = when {
                    r.title.endsWith(" matures") -> "fd"
                    "warranty" in r.title.lowercase() || "guarantee" in r.title.lowercase() -> "warranty"
                    else -> "expiry"
                }
                val subject = r.title.removeSuffix(" matures").removeSuffix(" ends").removeSuffix(" expires")
                ensure(IntentEntity(dedupeKey = IntentMatch.key(kind, r.memoryId, subject), kind = kind, subject = subject,
                    memoryId = r.memoryId, dueAt = r.atMillis, source = "feature"), if (r.atMillis < now - 2 * DAY) true else null)
            }
        }
        val all = dao.allIntents()
        // Subscriptions: the same small amount to the same merchant three months running. Asked once; dismiss to stop.
        runCatching {
            val asked = all.filter { it.kind == "sub_review" }.map { IntentMatch.norm(it.subject) }.toSet()
            val pays = dao.getAllExpenses().filter { it.type == com.keepsakeai.app.data.local.TxnType.EXPENSE }
                .map { IntentMatch.Payment(it.merchant, it.amount, it.timestamp) }
            IntentMatch.subscriptions(pays, now).forEach { (merchant, amount) ->
                if (IntentMatch.norm(merchant) in asked) return@forEach
                ensure(IntentEntity(dedupeKey = IntentMatch.key("sub_review", null, merchant), kind = "sub_review", subject = merchant,
                    amount = amount, source = "spotted", paramsJson = "{\"every\":90}",
                    suggestion = "${IntentMatch.rupees(amount)} a month. Still using it? Keep, or dismiss and cancel."), null)
            }
        }
        all.filter { IntentMatch.isOpen(it, now) }.forEach { i ->
            when (i.kind) {
                // A birthday or anniversary three weeks out brings a gift idea for that person.
                "birthday" -> {
                    val due = i.dueAt ?: return@forEach
                    if (due < now - 2 * DAY) { // passed without a tick: roll on to next year
                        dao.updateIntent(i.copy(status = DONE, closedAt = now, updatedAt = now, evidence = "passed"))
                        log(app, i.id, DONE, "passed"); repeat(app, i, now); return@forEach
                    }
                    val who = i.person ?: return@forEach
                    if (due - now <= 21 * DAY) {
                        val year = java.time.Instant.ofEpochMilli(due).atZone(java.time.ZoneId.systemDefault()).year
                        ensure(IntentEntity(dedupeKey = IntentMatch.key("gift", i.memoryId, "gift for $who ${i.subject} $year"), kind = "gift",
                            subject = "Gift for $who's ${i.subject}", person = who, memoryId = i.memoryId, dueAt = due, source = "birthday"), null)
                    }
                }
                // Back from a trip to where you meant to visit someone.
                "visit" -> if (i.suggestion == null) {
                    val want = IntentMatch.tokens("${i.subject} ${i.place.orEmpty()}")
                    all.firstOrNull { t -> t.kind == "trip" && t.status == DONE && (t.closedAt ?: 0) >= i.createdAt &&
                        (IntentMatch.tokens(t.subject) intersect want).any { it.length >= 4 } }
                        ?.let { t -> setSuggestion(app, i.id, "Back from ${t.subject}. Visited?") }
                }
            }
            if (IntentKinds.isOngoing(i.kind)) refreshProgress(app, i, now)
        }
    }

    private const val DAY = 24L * 60 * 60 * 1000

    /** One line per open intent, for Pilot to know what you're meaning to do. */
    suspend fun pilotContext(app: MindSpaceApp, max: Int = 25): String {
        val open = app.database.dao().openIntents().filter { IntentMatch.isOpen(it) }
            .sortedWith(compareBy<IntentEntity> { it.dueAt ?: Long.MAX_VALUE }.thenByDescending { it.createdAt }).take(max)
        if (open.isEmpty()) return ""
        return "Things the user means to do (open intents):\n" + open.joinToString("\n") { "- ${it.subject} (${IntentMatch.chip(it)})" }
    }
}
