package com.keepsakeai.app.people

import com.keepsakeai.app.agent.OutingJournal
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.preferences.Entity
import com.keepsakeai.app.data.preferences.matchEntity
import com.keepsakeai.app.places.Together
import java.time.Instant
import java.time.ZoneId

/**
 * Someone you used to see often and haven't for a while. Counted from cards you tagged "with them" or that mention
 * them, never from payments. Rules only: no AI. Pure and unit-tested.
 */
object KeepInTouch {
    data class Nudge(val person: Entity, val lastTogether: Long, val usualGapDays: Long, val daysSince: Long)

    private const val DAY = 24 * 60 * 60 * 1000L

    /** Days on which you were with [e], oldest first. */
    fun days(e: Entity, cards: List<MemoryEntity>, zone: ZoneId): List<Long> =
        cards.filter { m -> m.id in e.memoryIds || Together.people(m).any { matchEntity(listOf(e), "person", it) != null } }
            .map { Instant.ofEpochMilli(OutingJournal.takenAt(it)).atZone(zone).toLocalDate().toEpochDay() }
            .distinct().sorted()

    /**
     * The one person most overdue: at least 3 days together before, and now quiet for more than twice your usual gap
     * (and at least 6 weeks), but within the last year. People nudged in the last 60 days are skipped.
     */
    fun due(people: List<Entity>, cards: List<MemoryEntity>, now: Long, nudged: Map<String, Long>, zone: ZoneId = ZoneId.systemDefault()): Nudge? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
        return people.asSequence()
            .filter { it.type == "person" && !it.hidden && (nudged[it.key] ?: 0L) < now - 60 * DAY }
            .mapNotNull { e ->
                val d = days(e, cards, zone)
                if (d.size < 3) return@mapNotNull null
                val gaps = d.zipWithNext { a, b -> b - a }.sorted()
                val usual = gaps[gaps.size / 2].coerceAtLeast(14)
                val since = today - d.last()
                if (since > maxOf(42, 2 * usual) && since < 365) Nudge(e, d.last() * DAY, usual, since) else null
            }
            .maxByOrNull { it.daysSince.toDouble() / it.usualGapDays }
    }

    fun title(n: Nudge): String {
        val first = n.person.name.split(" ").first()
        val weeks = n.daysSince / 7
        return if (n.person.linked && !n.person.phone.isNullOrBlank()) "📞 Call $first? Last together $weeks weeks ago"
        else "👋 Catch up with $first? Last together $weeks weeks ago"
    }
}
