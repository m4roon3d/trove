package com.keepsakeai.app.people

import com.keepsakeai.app.data.preferences.Entity
import java.util.Locale

/**
 * Who to offer on the "Where should we eat tonight?" card. People you've actually been out with come first, then the
 * people trove knows best. Never you: your own name turns up on IDs, bills and mail sent to you, so it's often the
 * most-mentioned "person" of all. Pure and unit-tested.
 */
object EatCompany {
    private val titles = setOf("mr", "mrs", "ms", "miss", "dr", "shri", "sri", "smt", "prof")

    private fun words(s: String): List<String> = s.split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }

    /**
     * The name to show on a chip: the first real word, skipping initials and titles, in normal case.
     * "RAMANAN S V" → "Ramanan", "S V Ramanan" → "Ramanan", "Dr. Priya Rao" → "Priya". Null when there's no real word.
     */
    fun shortName(full: String): String? {
        val w = words(full).firstOrNull { it.length >= 2 && it.lowercase(Locale.ROOT) !in titles } ?: return null
        return if (w == w.uppercase(Locale.ROOT) || w == w.lowercase(Locale.ROOT))
            w.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) } else w
    }

    /** Words of three letters or more, lower-cased; a UPI ID gives the part before the @. */
    private fun keyWords(s: String): Set<String> =
        words(s.substringBefore('@')).map { it.lowercase(Locale.ROOT) }.filter { it.length >= 3 }.toSet()

    /**
     * Is [name] the user? True when every real word of it is in one of [selfNames]: "RAMANAN S V", "S V Ramanan" and
     * "Ramanan" all match "Ramanan S V". "Bhavana Ramanan" doesn't: "Bhavana" isn't one of the user's names.
     */
    fun isSelf(name: String, selfNames: Collection<String>): Boolean {
        val n = keyWords(name)
        if (n.isEmpty()) return false
        return selfNames.any { s -> keyWords(s).let { it.isNotEmpty() && it.containsAll(n) } }
    }

    /** The user's name when a saved fact states it, e.g. "My name is Ramanan S V" or "User's full name is Ramanan Srinivasan". */
    fun nameFromFact(fact: String): String? =
        Regex("\\bname is ([\\p{Lu}][\\p{L}.]*(?: [\\p{Lu}][\\p{L}.]*){0,3})").find(fact)?.groupValues?.get(1)?.trimEnd('.')

    /**
     * Up to [max] first names for the card. [outingPeople] are the names tagged on your outings ("with Bhavana"), one
     * entry per outing card. [selfNames] are your own names; [skipped] are short names you removed from the card.
     */
    fun usual(
        outingPeople: List<String>,
        entities: List<Entity>,
        selfNames: Collection<String>,
        skipped: Set<String> = emptySet(),
        max: Int = 4,
    ): List<String> {
        val fromOutings = outingPeople.groupingBy { it.trim() }.eachCount().entries
            .sortedByDescending { it.value }.map { it.key }
        val fromPeople = entities.filter { it.type == "person" && !it.hidden }
            .sortedByDescending { it.memoryIds.size + (if (it.linked) 2 else 0) + (if (it.added) 2 else 0) }
            .map { it.name }
        val skip = skipped.map { it.lowercase(Locale.ROOT) }.toSet()
        val selfShort = selfNames.mapNotNull { shortName(it)?.lowercase(Locale.ROOT) }.toSet()
        return (fromOutings + fromPeople)
            .filterNot { isSelf(it, selfNames) }
            .mapNotNull { shortName(it) }
            .filter { val k = it.lowercase(Locale.ROOT); k !in skip && k !in selfShort }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(max)
    }
}
