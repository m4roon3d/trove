package com.keepsakeai.app.places

import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.data.local.MemoryEntity

/**
 * Things to do with someone: a bucket-list card tagged "with Arun". When the calendar shows you're seeing them,
 * trove reminds you what's on your list together. Pure and unit-tested.
 */
object Together {
    const val PREFIX = "with "

    fun people(m: MemoryEntity): List<String> = m.tagsCsv.split(",").map { it.trim() }
        .filter { it.startsWith(PREFIX, ignoreCase = true) }.map { it.drop(PREFIX.length).trim() }.filter { it.isNotBlank() }.distinct()

    fun withPerson(m: MemoryEntity, name: String): MemoryEntity {
        val clean = name.trim().replace(",", " ")
        if (clean.isBlank() || people(m).any { it.equals(clean, true) }) return m
        val tags = m.tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return m.copy(tagsCsv = (tags + "$PREFIX$clean").joinToString(","))
    }

    fun withoutPerson(m: MemoryEntity, name: String): MemoryEntity =
        m.copy(tagsCsv = m.tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() && !it.equals("$PREFIX$name", true) }.joinToString(","))

    /** Does this event look like seeing [person]? Their first name as a whole word in the title or location. */
    fun mentions(e: CalEvent, person: String): Boolean {
        val first = person.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.length >= 3 } ?: return false
        return Regex("\\b${Regex.escape(first)}\\b", RegexOption.IGNORE_CASE).containsMatchIn("${e.title} ${e.location}")
    }

    data class Meet(val event: CalEvent, val person: String, val items: List<MemoryEntity>)

    /** Upcoming events with someone you have open plans with, and those plans. */
    fun meets(events: List<CalEvent>, all: List<MemoryEntity>): List<Meet> {
        val open = all.filter { (BucketList.isPlace(it) || BucketList.isWatch(it)) && people(it).isNotEmpty() }
        return events.flatMap { e ->
            open.flatMap { m -> people(m).filter { mentions(e, it) }.map { p -> p to m } }
                .groupBy({ it.first.lowercase() }, { it }).map { (_, pairs) -> Meet(e, pairs.first().first, pairs.map { it.second }.distinctBy { it.id }) }
        }
    }

    fun message(meet: Meet): Pair<String, String> {
        val names = meet.items.take(3).joinToString(", ") { BucketList.name(it) }
        return "Seeing ${meet.person} ${meet.event.timeLabel()}" to "On your list together: $names" + if (meet.items.size > 3) " and more" else ""
    }
}
