package com.keepsakeai.app.intents.engine

import com.keepsakeai.app.data.local.IntentEntity
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** The engine's pure parts: keys, matching evidence to intents, labels. Unit-tested. */
object IntentMatch {
    const val OPEN = "open"
    const val SNOOZED = "snoozed"
    const val DONE = "done"
    const val DISMISSED = "dismissed"

    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ").take(60)

    fun key(kind: String, memoryId: Long?, subject: String) = "$kind|${memoryId ?: 0}|${norm(subject)}"

    /** Words that say nothing about which place or product it is. */
    private val generic = setOf(
        "the", "and", "with", "for", "from", "near", "at", "in", "of", "a", "an", "to",
        "bank", "payment", "payments", "pay", "paid", "upi", "card", "pvt", "private", "ltd", "limited", "india",
        "online", "store", "shop", "services", "service", "company", "co", "llp", "inc", "restaurant", "cafe", "bar",
        "new", "my", "our", "try", "buy", "book", "bill", "the", "and", "place",
    )

    fun tokens(s: String): Set<String> = norm(s).split(" ").filter { it.length >= 3 && it !in generic }.toSet()

    /**
     * Does a payment to [merchant] look like this intent being done? The merchant must name the subject: the whole
     * subject inside the merchant (or the reverse), or a distinctive word (4+ letters) in common.
     */
    fun paymentMatches(subject: String, merchant: String): Boolean {
        val a = norm(subject)
        val b = norm(merchant)
        if (a.length >= 3 && b.length >= 3 && (b.contains(a) || a.contains(b))) return true
        return (tokens(subject) intersect tokens(merchant)).any { it.length >= 4 }
    }

    private val emailCue = mapOf(
        "book" to Regex("(?i)\\b(confirm|confirmed|booked|booking|appointment|scheduled)\\b"),
        "cancel" to Regex("(?i)\\b(cancel(l)?ed|cancellation|unsubscribed)\\b"),
        "renew" to Regex("(?i)\\b(renew(ed|al)?|policy issued|extended)\\b"),
        "event" to Regex("(?i)\\b(ticket|tickets|booking|booked|e-?ticket)\\b"),
        "trip" to Regex("(?i)\\b(booking|booked|ticket|pnr|reservation|check-?in|itinerary)\\b"),
        "return_item" to Regex("(?i)\\b(refund(ed)?|return(ed)? (request|picked|received)|pickup (done|completed))\\b"),
        "course" to Regex("(?i)\\b(completed|certificate|congratulations|you('ve| have) finished)\\b"),
        "fd" to Regex("(?i)\\b(matur(ed|ity)|renewed|closed|proceeds)\\b"),
        "claim" to Regex("(?i)\\b(claim|reimburse(d|ment)?)\\b.*\\b(approved|settled|paid|credited|processed)\\b"),
        "tax" to Regex("(?i)\\b(itr|income tax return|acknowledg(e)?ment|e-?verified|challan)\\b"),
        "appointment" to Regex("(?i)\\b(confirm(ed)?|appointment|scheduled|visit summary|prescription)\\b"),
        "expiry" to Regex("(?i)\\b(renew(ed|al)?|issued|extended|valid (till|until|upto))\\b"),
        "document" to Regex("(?i)\\b(updated|issued|approved|linked|successfully|generated)\\b"),
    )

    /** Does an email look like this intent happening (a booking confirmation for it, a cancellation of it)? */
    fun emailMatches(kind: String, subject: String, email: String): Boolean {
        val cue = emailCue[kind] ?: return false
        if (!cue.containsMatchIn(email)) return false
        val want = tokens(subject)
        if (want.isEmpty()) return false
        val have = tokens(email)
        // Most of the subject's words, and at least one distinctive one.
        val hit = want intersect have
        // Short subjects ("file ITR") can rest on one short word, since the cue already says what kind of email it is.
        return (hit.any { it.length >= 4 } || want.size <= 2) && hit.isNotEmpty() && hit.size * 2 >= want.size
    }

    private val payWords = Regex("(?i)\\b(pay|paid|bill|recharge|renew|premium|emi|fees?|rent|subscription|dues?)\\b")

    /**
     * A to-do or reminder like "Pay Airtel mobile bill" that this payment settles: it reads like a payment, names the
     * merchant, and the payment isn't weeks before it was due (last month's bill doesn't tick off this month's).
     */
    fun settlesByPayment(text: String, due: Long?, merchant: String, paidAt: Long): Boolean =
        payWords.containsMatchIn(text) && paymentMatches(text, merchant) &&
            (due == null || paidAt >= due - 20L * 24 * 60 * 60 * 1000)

    /** A credit of this size is the money you were waiting for (within ₹1, or within 2% for larger sums). */
    fun creditMatches(expected: Double?, got: Double): Boolean {
        if (expected == null || expected <= 0) return false
        return kotlin.math.abs(expected - got) <= maxOf(1.0, expected * 0.02)
    }

    // ── Params: the per-kind extras kept as JSON on the row ──

    fun params(i: IntentEntity): org.json.JSONObject = runCatching { org.json.JSONObject(i.paramsJson) }.getOrElse { org.json.JSONObject() }
    fun withParam(i: IntentEntity, k: String, v: Any?): IntentEntity =
        i.copy(paramsJson = params(i).apply { if (v == null) remove(k) else put(k, v) }.toString())
    fun every(i: IntentEntity): Int? = params(i).optInt("every", 0).takeIf { it > 0 } ?: IntentKinds.of(i.kind)?.repeatDays
    fun target(i: IntentEntity): Double? = params(i).optDouble("target", Double.NaN).takeIf { !it.isNaN() && it > 0 }

    /** When a repeating intent comes round again: yearly and monthly keep the calendar day; others add days. */
    fun nextDue(from: Long, every: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
        val d = java.time.Instant.ofEpochMilli(from).atZone(zone)
        val next = when (every) { 365, 366 -> d.plusYears(1); in 28..31 -> d.plusMonths(1); else -> d.plusDays(every.toLong()) }
        return next.toInstant().toEpochMilli()
    }

    /** Key for the next round of a repeating intent: the same intent, dated. */
    fun repeatKey(i: IntentEntity, due: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        i.dedupeKey.substringBefore("#") + "#" + java.time.Instant.ofEpochMilli(due).atZone(zone).toLocalDate()

    /** Monday-start week, for habit check-ins. */
    fun weekStart(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().with(java.time.DayOfWeek.MONDAY)
            .atStartOfDay(zone).toInstant().toEpochMilli()

    fun monthStart(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** ₹2,00,000: Indian grouping, the same on every phone. */
    fun rupees(v: Double): String {
        val n = Math.round(v)
        val digits = kotlin.math.abs(n).toString()
        val grouped = if (digits.length <= 3) digits else {
            val head = digits.dropLast(3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + digits.takeLast(3)
        }
        return (if (n < 0) "-₹" else "₹") + grouped
    }

    /** "2 of 3 this week", "₹40,000 of ₹2,00,000", "₹5,200 of ₹8,000 this month". */
    fun progressText(kind: String, done: Double, target: Double?): String? = when (IntentKinds.of(kind)?.progress) {
        IntentKinds.Progress.CHECKINS -> "${done.toInt()} of ${(target ?: 3.0).toInt()} this week"
        IntentKinds.Progress.AMOUNT -> rupees(done) + (target?.let { " of " + rupees(it) } ?: " so far")
        IntentKinds.Progress.BUDGET -> rupees(done) + (target?.let { " of " + rupees(it) } ?: "") + " this month"
        else -> null
    }

    data class Payment(val merchant: String, val amount: Double, val at: Long)

    /**
     * Payments that look like a subscription: the same merchant, a similar small amount (within 5%), in at least
     * three different months of the last four. Returns merchant name → typical amount.
     */
    fun subscriptions(payments: List<Payment>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Map<String, Double> {
        val since = now - 125L * 24 * 60 * 60 * 1000
        return payments.filter { it.at >= since && it.amount in 49.0..3000.0 && tokens(it.merchant).isNotEmpty() }
            .groupBy { norm(it.merchant) }
            .mapNotNull { (_, list) ->
                val amounts = list.map { it.amount }.sorted()
                val median = amounts[amounts.size / 2]
                val steady = list.filter { kotlin.math.abs(it.amount - median) <= median * 0.05 }
                val months = steady.map { java.time.Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().withDayOfMonth(1) }.toSet()
                if (months.size >= 3) list.maxBy { it.at }.merchant to median else null
            }.toMap()
    }

    fun isOpen(i: IntentEntity, now: Long = System.currentTimeMillis()) =
        i.status == OPEN || (i.status == SNOOZED && (i.snoozeUntil ?: 0) <= now)

    /** Due date from "2026-12-15" or "2026-12-15T19:00", at 9 am local for a bare date. */
    fun parseDue(s: String?, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val t = s?.trim()?.takeIf { it.length >= 10 } ?: return null
        return runCatching { java.time.LocalDateTime.parse(t.take(16)).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(t.take(10)).atTime(9, 0).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
    }

    /** "watch · with Arun · by 18 Dec". */
    fun chip(i: IntentEntity, zone: ZoneId = ZoneId.systemDefault()): String {
        val kind = IntentKinds.of(i.kind)
        val label = when (i.status) {
            DONE -> kind?.doneLabel ?: "done"
            DISMISSED -> "dismissed"
            else -> kind?.label ?: i.kind
        }
        val due = i.dueAt?.let {
            java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
        }
        val person = i.person?.let {
            when (i.kind) {
                "gift" -> "for $it"
                "birthday" -> "$it's"
                "lend" -> "with $it"
                "borrow" -> "from $it"
                "thank", "reply", "call", "visit" -> it
                else -> "with $it"
            }
        }
        return listOfNotNull(
            label,
            person,
            params(i).optString("progress").takeIf { it.isNotBlank() && i.status != DISMISSED },
            due?.let { if (i.status == DONE) null else "by $it" },
            if (i.status == SNOOZED) "snoozed" else null,
        ).joinToString(" · ")
    }
}
