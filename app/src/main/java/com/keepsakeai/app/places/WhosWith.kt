package com.keepsakeai.app.places

import com.keepsakeai.app.agent.OutingJournal
import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.data.local.MemoryEntity

/**
 * After an outing (photos from one café, restaurant or place), asks who you were with, once, so the outing
 * journal and split & settle know. Suggests your usual people and anyone named in a calendar event at that time.
 */
object WhosWith {
    const val SOLO = "just me"
    private const val MIN = 60_000L

    data class Ask(val outing: OutingJournal.Outing, val suggestions: List<String>) {
        val key get() = outing.key.replace("journal:", "whos:")
    }

    private fun answered(m: MemoryEntity) = Together.people(m).isNotEmpty() || m.tagsCsv.split(",").any { it.trim().equals(SOLO, true) }

    /** The latest outing that ended 30 minutes to 2 days ago and nobody has been named for, if any. */
    fun pending(recent: List<MemoryEntity>, all: List<MemoryEntity>, events: List<CalEvent>, skipped: Set<String>, now: Long): Ask? {
        val o = OutingJournal.outings(recent)
            .filter { now - it.end in (30 * MIN)..(2 * 24 * 60 * MIN) && it.cards.none(::answered) }
            .lastOrNull { "whos:" + it.cards.minOf { c -> c.id } !in skipped } ?: return null
        return Ask(o, suggestions(o, all, events))
    }

    /** Names from a calendar event during the outing first, then the people you tag most. */
    fun suggestions(o: OutingJournal.Outing, all: List<MemoryEntity>, events: List<CalEvent>): List<String> {
        val fromCal = events.filter { e -> e.begin <= o.end + 60 * MIN && e.end >= o.start - 60 * MIN }
            .flatMap { e -> Regex("\\bwith ([A-Z][\\p{L}]+(?: [A-Z][\\p{L}]+)?)").findAll(e.title).map { it.groupValues[1] }.toList() }
        val usual = all.flatMap { Together.people(it) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return (fromCal + usual).distinctBy { it.lowercase() }.take(6)
    }

    /** The outing's cards with these people (or "just me") on them. */
    fun tagged(cards: List<MemoryEntity>, names: List<String>): List<MemoryEntity> =
        if (names.isEmpty()) cards.map { m ->
            m.copy(tagsCsv = (m.tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() } + SOLO).distinct().joinToString(","))
        } else cards.map { m -> names.fold(m) { acc, n -> Together.withPerson(acc, n) } }
}
