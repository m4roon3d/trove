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
        return hit.any { it.length >= 4 } && hit.size * 2 >= want.size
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
        return listOfNotNull(
            label,
            i.person?.let { if (i.kind == "gift") "for $it" else "with $it" },
            due?.let { if (i.status == DONE) null else "by $it" },
            if (i.status == SNOOZED) "snoozed" else null,
        ).joinToString(" · ")
    }
}
